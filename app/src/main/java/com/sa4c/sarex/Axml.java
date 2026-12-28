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
