package com.sa4c.sarex;

import com.reandroid.apk.ApkBundle;
import com.reandroid.apk.ApkModule;
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock;
import com.reandroid.arsc.chunk.xml.ResXmlAttribute;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Split APK merge and APK clone. The output is unsigned. */
public final class ApkTools {
    public static void merge(File folder, File out) throws IOException {
        try (ApkBundle bundle = new ApkBundle()) {
            bundle.loadApkDirectory(folder);
            try (ApkModule module = bundle.mergeModules()) {
                clean(module.getAndroidManifest().getManifestElement());
                module.writeApk(out);
            }
        }
    }

    private static void clean(ResXmlElement element) {
        List<ResXmlAttribute> drop = new ArrayList<>();
        for (Iterator<ResXmlAttribute> a = element.getAttributes(); a.hasNext(); ) {
            ResXmlAttribute x = a.next();
            String n = x.getName();
            if ("isSplitRequired".equals(n) || "requiredSplitTypes".equals(n) || "splitTypes".equals(n)) drop.add(x);
        }
        for (ResXmlAttribute x : drop) element.removeAttribute(x);
        List<ResXmlElement> children = new ArrayList<>();
        for (Iterator<ResXmlElement> c = element.getElements(); c.hasNext(); ) children.add(c.next());
        for (ResXmlElement child : children) {
            ResXmlAttribute name = child.searchAttributeByResourceId(0x01010003);
            String v = name == null ? null : name.getValueAsString();
            if ("meta-data".equals(child.getName()) && v != null && v.startsWith("com.android.vending.splits")) child.removeSelf();
            else clean(child);
        }
    }

    public static void cloneApk(File source, File out, String id) throws IOException {
        if (!id.matches("[a-zA-Z]\\w*(\\.[a-zA-Z]\\w*)+")) throw new IOException("package ID সঠিক নয়");
        try (ApkModule module = ApkModule.loadApkFile(source)) {
            AndroidManifestBlock manifest = module.getAndroidManifest();
            String old = manifest.getPackageName();
            rename(manifest.getManifestElement(), old, id);
            manifest.setPackageName(id);
            manifest.refreshFull();
            module.writeApk(out);
        }
    }

    private static void rename(ResXmlElement element, String old, String id) {
        String tag = element.getName();
        for (Iterator<ResXmlAttribute> a = element.getAttributes(); a.hasNext(); ) {
            ResXmlAttribute x = a.next();
            String v = x.getValueAsString();
            if (v == null) continue;
            int res = x.getNameId();
            if (res == 0x01010018) { // authorities
                String[] parts = v.split(";");
                for (int i = 0; i < parts.length; i++)
                    parts[i] = parts[i].contains(old) ? parts[i].replace(old, id) : id + "." + parts[i];
                x.setValueAsString(String.join(";", parts));
            } else if (res == 0x01010003 && (tag.equals("permission") || tag.equals("uses-permission")) && v.startsWith(old + ".")) {
                x.setValueAsString(id + v.substring(old.length()));
            } else if (res == 0x01010003 && (tag.equals("application") || tag.equals("activity") || tag.equals("service")
                    || tag.equals("receiver") || tag.equals("provider"))) {
                if (v.startsWith(".")) x.setValueAsString(old + v);
                else if (!v.contains(".")) x.setValueAsString(old + "." + v);
            }
        }
        for (Iterator<ResXmlElement> c = element.getElements(); c.hasNext(); ) rename(c.next(), old, id);
    }
}
