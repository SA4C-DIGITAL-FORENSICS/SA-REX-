package com.sa4c.sarex;

import com.reandroid.arsc.chunk.TableBlock;
import com.reandroid.arsc.model.ResourceEntry;
import com.reandroid.arsc.value.Entry;
import com.reandroid.arsc.value.ValueItem;
import com.reandroid.arsc.value.ValueType;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Edits values (string, color, bool, int, array, style) inside resources.arsc. */
public final class Arsc implements Values {
    private final TableBlock table;
    private final List<ValueItem> values = new ArrayList<>();
    private final List<String> names = new ArrayList<>();

    public Arsc(byte[] data) throws IOException {
        if (data.length < 12 || data[0] != 2 || data[1] != 0) throw new IOException("এটি resources.arsc নয়");
        table = TableBlock.load(new ByteArrayInputStream(data));
        Iterator<ResourceEntry> resources = table.getResources();
        while (resources.hasNext()) {
            ResourceEntry resource = resources.next();
            Iterator<Entry> entries = resource.iterator();
            while (entries.hasNext()) {
                Entry entry = entries.next();
                if (entry == null || entry.isNull()) continue;
                String name = resource.getType() + "/" + resource.getName() + " [" + entry.getResConfig().getQualifiers() + "]";
                if (entry.isComplex()) {
                    int n = 0;
                    for (Object item : entry.getResTableMapEntry()) add((ValueItem) item, name + " #" + n++);
                } else add(entry.getResValue(), name);
            }
        }
    }

    private void add(ValueItem value, String name) {
        if (value == null || value.getValueType() == null) return;
        values.add(value);
        names.add(name);
    }

    public int size() { return values.size(); }

    public String label(int i) { return names.get(i) + " = " + value(i); }

    public String value(int i) {
        ValueItem v = values.get(i);
        ValueType type = v.getValueType();
        if (type == ValueType.STRING) {
            String text = v.getValueAsString();
            return text == null ? "" : text;
        }
        if (type == ValueType.BOOLEAN) return String.valueOf(v.getData() != 0);
        if (type == ValueType.DEC) return String.valueOf(v.getData());
        if (type.name().startsWith("COLOR")) return String.format("#%08X", v.getData());
        return String.format("0x%08X", v.getData());
    }

    public boolean editable(int i) { return true; }

    public void set(int i, String text) {
        ValueItem v = values.get(i);
        ValueType type = v.getValueType();
        String t = text.trim();
        if (type == ValueType.STRING) v.setValueAsString(text);
        else if (type == ValueType.BOOLEAN) {
            if (!t.equals("true") && !t.equals("false")) throw new IllegalArgumentException("true বা false লিখুন");
            v.setData(t.equals("true") ? -1 : 0);
        } else if (t.startsWith("#") && t.length() == 9) v.setData((int) Long.parseLong(t.substring(1), 16));
        else if (t.startsWith("0x")) v.setData((int) Long.parseLong(t.substring(2), 16));
        else v.setData(Integer.parseInt(t));
    }

    public byte[] bytes() {
        table.refresh();
        return table.getBytes();
    }
}
