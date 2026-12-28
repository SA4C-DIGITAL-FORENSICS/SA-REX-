package com.sa4c.sarex;

import com.reandroid.arsc.chunk.TableBlock;
import com.reandroid.arsc.model.ResourceEntry;
import com.reandroid.arsc.value.Entry;
import com.reandroid.arsc.value.ValueType;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Shows each default string beside one language, and adds or changes that translation. */
public final class Translation implements Values {
    private final TableBlock table;
    private final String language;
    private final List<ResourceEntry> resources = new ArrayList<>();

    public Translation(byte[] data, String language) throws IOException {
        if (data.length < 12 || data[0] != 2 || data[1] != 0) throw new IOException("এটি resources.arsc নয়");
        if (!language.matches("[a-z]{2,3}(-r[A-Z]{2})?")) throw new IOException("ভাষার code যেমন bn, hi বা pt-rBR");
        this.language = language;
        table = TableBlock.load(new ByteArrayInputStream(data));
        Iterator<ResourceEntry> all = table.getResources();
        while (all.hasNext()) {
            ResourceEntry resource = all.next();
            if ("string".equals(resource.getType()) && text(resource, "") != null) resources.add(resource);
        }
    }

    private static String text(ResourceEntry resource, String qualifiers) {
        Iterator<Entry> entries = resource.iterator();
        while (entries.hasNext()) {
            Entry e = entries.next();
            if (e == null || e.isNull() || e.isComplex() || e.getResValue() == null) continue;
            if (e.getResValue().getValueType() == ValueType.STRING && e.getResConfig().getQualifiers().equals(qualifiers))
                return e.getResValue().getValueAsString();
        }
        return null;
    }

    public int size() { return resources.size(); }

    public String label(int i) {
        ResourceEntry r = resources.get(i);
        String translated = text(r, "-" + language);
        return r.getName() + "\n" + text(r, "") + "\n→ " + (translated == null ? "(অনুবাদ নেই)" : translated);
    }

    public String value(int i) {
        String translated = text(resources.get(i), "-" + language);
        return translated != null ? translated : text(resources.get(i), "");
    }

    public boolean editable(int i) { return true; }

    public void set(int i, String value) {
        ResourceEntry r = resources.get(i);
        r.getPackageBlock().getOrCreate(language, "string", r.getName()).setValueAsString(value);
    }

    public byte[] bytes() {
        table.refresh();
        return table.getBytes();
    }
}
