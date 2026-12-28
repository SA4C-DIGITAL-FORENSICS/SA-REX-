package com.sa4c.sarex;

import com.reandroid.arsc.chunk.xml.ResXmlAttribute;
import com.reandroid.arsc.chunk.xml.ResXmlDocument;
import com.reandroid.arsc.chunk.xml.ResXmlElement;
import com.reandroid.arsc.value.ValueType;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Edits attribute values of a binary XML file (AndroidManifest.xml, layouts) in place. */
public final class Axml implements Values {
    private final ResXmlDocument document = new ResXmlDocument();
    private final List<ResXmlAttribute> attributes = new ArrayList<>();
    private final List<String> owners = new ArrayList<>();

    public Axml(byte[] data) throws IOException {
        if (data.length < 8 || data[0] != 3 || data[1] != 0) throw new IOException("এটি binary XML নয়");
        document.readBytes(new ByteArrayInputStream(data));
        walk(document.getDocumentElement());
    }

    private static final String[] FLAGS = {"debuggable", "allowBackup", "usesCleartextTraffic", "extractNativeLibs", "requestLegacyExternalStorage", "largeHeap"};
    private static final int[] IDS = {0x0101000f, 0x01010280, 0x010104ec, 0x010104ea, 0x01010603, 0x0101035a};

    private ResXmlElement application() {
        Iterator<ResXmlElement> c = document.getDocumentElement().getElements("application");
        return c.hasNext() ? c.next() : null;
    }

    private void reload() {
        attributes.clear();
        owners.clear();
        walk(document.getDocumentElement());
    }

    public boolean removable(int i) { return true; }

    public void remove(int i) {
        ResXmlAttribute a = attributes.get(i);
        a.removeSelf();
        reload();
    }

    public String[] flags() { return application() == null ? new String[0] : FLAGS; }

    public void addFlag(String name) {
        for (int i = 0; i < FLAGS.length; i++)
            if (FLAGS[i].equals(name)) application().getOrCreateAndroidAttribute(name, IDS[i]).setValueAsBoolean(true);
        reload();
    }

    /** tag "uses-permission" adds a permission; otherwise sets android:name=value on the first such element. */
    public void addCustom(String tag, String name, String value) {
        ResXmlElement root = document.getDocumentElement();
        ResXmlElement target;
        if (tag.startsWith("+")) { // new child of <application>, e.g. +activity
            if (application() == null) throw new IllegalArgumentException("application নেই");
            target = application().newElement(tag.substring(1));
            name = "name";
        } else if (tag.equals("uses-permission")) {
            target = root.newElement(tag);
            name = "name";
        } else if (tag.equals("manifest")) target = root;
        else if (tag.equals("application")) target = application();
        else {
            if (application() == null) throw new IllegalArgumentException("application নেই");
            Iterator<ResXmlElement> c = application().getElements(tag);
            target = c.hasNext() ? c.next() : null;
        }
        if (target == null) throw new IllegalArgumentException("element পাওয়া যায়নি: " + tag);
        int id;
        try {
            id = Class.forName("android.R$attr").getField(name).getInt(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("অজানা android attribute: " + name);
        }
        ResXmlAttribute a = target.getOrCreateAndroidAttribute(name, id);
        if (value.equals("true") || value.equals("false")) a.setValueAsBoolean(value.equals("true"));
        else if (value.matches("-?\\d{1,9}")) a.setTypeAndData(ValueType.DEC, Integer.parseInt(value));
        else a.setValueAsString(value);
        reload();
    }

    public void removeElement(int i) {
        ResXmlElement e = attributes.get(i).getParentElement();
        String tag = e.getName();
        if (tag.equals("manifest") || tag.equals("application")) throw new IllegalArgumentException(tag + " মোছা যাবে না");
        e.removeSelf();
        reload();
    }

    private void walk(ResXmlElement element) {
        Iterator<ResXmlAttribute> a = element.getAttributes();
        while (a.hasNext()) {
            attributes.add(a.next());
            owners.add(element.getName());
        }
        Iterator<ResXmlElement> c = element.getElements();
        while (c.hasNext()) walk(c.next());
    }

    public int size() { return attributes.size(); }

    public String label(int i) { return "<" + owners.get(i) + "> " + attributes.get(i).getName(true) + " = " + value(i); }

    public String value(int i) {
        ResXmlAttribute a = attributes.get(i);
        ValueType type = a.getValueType();
        if (type == ValueType.STRING) return a.getValueAsString();
        if (type == ValueType.BOOLEAN) return String.valueOf(a.getValueAsBoolean());
        if (type == ValueType.DEC) return String.valueOf(a.getData());
        return "@0x" + Integer.toHexString(a.getData());
    }

    public boolean editable(int i) {
        ValueType type = attributes.get(i).getValueType();
        return type == ValueType.STRING || type == ValueType.BOOLEAN || type == ValueType.DEC;
    }

    public void set(int i, String text) {
        ResXmlAttribute a = attributes.get(i);
        ValueType type = a.getValueType();
        if (type == ValueType.STRING) a.setValueAsString(text);
        else if (type == ValueType.DEC) a.setData(Integer.parseInt(text.trim()));
        else if (type == ValueType.BOOLEAN) {
            if (!text.equals("true") && !text.equals("false")) throw new IllegalArgumentException("true বা false লিখুন");
            a.setValueAsBoolean(text.equals("true"));
        } else throw new IllegalArgumentException("এই ধরনের মান বদলানো যায় না");
    }

    public byte[] bytes() {
        document.refreshFull();
        return document.getBytes();
    }
}
