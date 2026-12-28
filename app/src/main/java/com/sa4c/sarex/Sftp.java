package com.sa4c.sarex;

import com.jcraft.jsch.*;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

/** SFTP client only; nothing listens on this phone. The server key is checked before the password is sent. */
public final class Sftp implements AutoCloseable, HostKeyRepository {
    private final String trusted;
    private String seen = "";
    private Session session;
    private ChannelSftp channel;

    public static final class Unknown extends Exception {
        public final String fingerprint;
        Unknown(String f) { super("অচেনা server key: " + f); fingerprint = f; }
    }

    public Sftp(String host, int port, String user, String password, String trustedFingerprint) throws Exception {
        trusted = trustedFingerprint;
        JSch jsch = new JSch();
        jsch.setHostKeyRepository(this);
        session = jsch.getSession(user, host, port);
        session.setPassword(password);
        session.setConfig("StrictHostKeyChecking", "yes");
        try {
            session.connect(15000);
            channel = (ChannelSftp) session.openChannel("sftp");
            channel.connect(15000);
        } catch (JSchException e) {
            session.disconnect();
            if (!seen.isEmpty() && !seen.equals(trusted)) throw new Unknown(seen);
            throw e;
        }
    }

    @Override public int check(String host, byte[] key) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(key)) hex.append(String.format("%02x", b));
            seen = hex.toString();
        } catch (Exception e) { return NOT_INCLUDED; }
        return seen.equals(trusted) ? OK : NOT_INCLUDED;
    }
    @Override public void add(HostKey key, UserInfo info) {}
    @Override public void remove(String host, String type) {}
    @Override public void remove(String host, String type, byte[] key) {}
    @Override public String getKnownHostsRepositoryID() { return "sarex"; }
    @Override public HostKey[] getHostKey() { return new HostKey[0]; }
    @Override public HostKey[] getHostKey(String host, String type) { return new HostKey[0]; }

    public List<String> list(String path) throws SftpException {
        Vector<?> rows = channel.ls(path);
        List<String> out = new ArrayList<>();
        for (Object row : rows) {
            ChannelSftp.LsEntry e = (ChannelSftp.LsEntry) row;
            if (e.getFilename().equals(".") || e.getFilename().equals("..")) continue;
            out.add(e.getFilename() + (e.getAttrs().isDir() ? "/" : ""));
        }
        java.util.Collections.sort(out);
        return out;
    }
    public void download(String remote, String local) throws SftpException { channel.get(remote, local); }
    public void upload(String local, String remote) throws SftpException { channel.put(local, remote); }
    @Override public void close() { if (session != null) session.disconnect(); }
}
