package com.sa4c.sarex;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import jcifs.CIFSContext;
import jcifs.context.SingletonContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbFile;
import okhttp3.Credentials;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** SMB and WebDAV. Folder entries end with "/". */
public final class Net {
    private static CIFSContext smb(String user, String password) {
        CIFSContext base = SingletonContext.getInstance();
        return user.isEmpty() ? base.withGuestCrendentials() : base.withCredentials(new NtlmPasswordAuthenticator("", user, password));
    }

    public static List<String> smbList(String url, String user, String password) throws IOException {
        List<String> out = new ArrayList<>();
        try (SmbFile folder = new SmbFile(url.endsWith("/") ? url : url + "/", smb(user, password))) {
            for (SmbFile f : folder.listFiles()) {
                out.add(f.getName());
                f.close();
            }
        }
        return out;
    }

    public static void smbGet(String url, String user, String password, File to) throws IOException {
        try (SmbFile f = new SmbFile(url, smb(user, password)); InputStream in = f.getInputStream()) {
            save(in, to);
        }
    }

    public static void smbPut(String url, String user, String password, File from) throws IOException {
        try (SmbFile f = new SmbFile(url, smb(user, password))) {
            if (f.exists()) throw new IOException("server-এ আছে: " + from.getName());
            try (OutputStream out = f.getOutputStream()) {
                java.nio.file.Files.copy(from.toPath(), out);
            }
        }
    }

    private static Response dav(Request.Builder request, String user, String password) throws IOException {
        if (!user.isEmpty()) request.header("Authorization", Credentials.basic(user, password, java.nio.charset.StandardCharsets.UTF_8));
        Response r = new OkHttpClient().newCall(request.build()).execute();
        if (!r.isSuccessful()) {
            r.close();
            throw new IOException("HTTP " + r.code());
        }
        return r;
    }

    public static List<String> davList(String url, String user, String password) throws Exception {
        String folder = url.endsWith("/") ? url : url + "/";
        List<String> out = new ArrayList<>();
        try (Response r = dav(new Request.Builder().url(folder).method("PROPFIND", null).header("Depth", "1"), user, password)) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            NodeList items = factory.newDocumentBuilder().parse(r.body().byteStream()).getElementsByTagNameNS("DAV:", "response");
            String self = trim(r.request().url().encodedPath());
            for (int i = 0; i < items.getLength(); i++) {
                Element item = (Element) items.item(i);
                String href = item.getElementsByTagNameNS("DAV:", "href").item(0).getTextContent().trim();
                String path = trim(r.request().url().resolve(href).encodedPath());
                if (path.equals(self)) continue;
                String name = URLDecoder.decode(path.substring(path.lastIndexOf('/') + 1).replace("+", "%2B"), "UTF-8");
                boolean isFolder = item.getElementsByTagNameNS("DAV:", "collection").getLength() > 0;
                out.add(isFolder ? name + "/" : name);
            }
        }
        return out;
    }

    private static String trim(String path) {
        return path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    public static void davGet(String url, String user, String password, File to) throws IOException {
        try (Response r = dav(new Request.Builder().url(url), user, password)) {
            save(r.body().byteStream(), to);
        }
    }

    public static void davPut(String url, String user, String password, File from) throws IOException {
        dav(new Request.Builder().url(url).header("If-None-Match", "*").put(RequestBody.create(from, null)), user, password).close();
    }

    private static void save(InputStream in, File to) throws IOException {
        if (to.exists()) throw new IOException(to.getName() + " আগে থেকেই আছে");
        boolean done = false;
        try (OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[65536];
            for (int n; (n = in.read(buffer)) >= 0; ) out.write(buffer, 0, n);
            done = true;
        } finally {
            if (!done) to.delete();
        }
    }
}
