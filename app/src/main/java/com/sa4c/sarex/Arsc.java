package com.sa4c.sarex;

import com.reandroid.arsc.chunk.TableBlock;
import com.reandroid.arsc.model.ResourceEntry;
import com.reandroid.arsc.value.Entry;
import com.reandroid.arsc.value.ResValue;
import com.reandroid.arsc.value.ValueType;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Edits string values inside resources.arsc. */
public final class Arsc implements Values {
    private final TableBlock table;
    private final List<ResValue> values = new ArrayList<>();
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
                if (entry == null || entry.isNull() || entry.isComplex()) continue;
                ResValue value = entry.getResValue();
                if (value == null || value.getValueType() != ValueType.STRING) continue;
                if (!"string".equals(resource.getType())) continue;
                values.add(value);
                names.add(resource.getName() + " [" + entry.getResConfig().getQualifiers() + "]");
            }
        }
    }

    public int size() { return values.size(); }

    public String label(int i) { return names.get(i) + " = " + value(i); }

    public String value(int i) {
        String text = values.get(i).getValueAsString();
        return text == null ? "" : text;
    }

    public boolean editable(int i) { return true; }

    public void set(int i, String text) { values.get(i).setValueAsString(text); }

    public byte[] bytes() {
        table.refresh();
        return table.getBytes();
    }
}
