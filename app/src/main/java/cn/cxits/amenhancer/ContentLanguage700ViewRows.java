package cn.cxits.amenhancer;

import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Render-only updates for bound player and RecyclerView labels. */
final class ContentLanguage700ViewRows {
    private static final Pattern SEPARATOR = Pattern.compile(" [·•] ");
    private final Field logicalTitle, explicit;
    private final Method formatTitle;
    private final Map<TextView, Row> rows = new WeakHashMap<>();
    private int failures;

    ContentLanguage700ViewRows(Field logicalTitle, Field explicit, Method formatTitle) {
        this.logicalTitle = logicalTitle;
        this.explicit = explicit;
        this.formatTitle = formatTitle;
    }

    void bind(TextView title, TextView credit, Object carrier, Field item, Object owner,
            ContentLanguage700Metadata.Key key, String[] labels, String surface) throws Exception {
        if (title == null) return;
        Row row = rows.get(title);
        if (row != null && !row.same(credit, carrier, owner, key, labels)) {
            unbind(title);
            row = null;
        }
        if (key == null) return;
        if (row == null) {
            row = new Row(credit, carrier, item, owner, key, labels, surface);
            rows.put(title, row);
            title.addOnAttachStateChangeListener(attachment);
        }
        apply(title, row);
    }

    void unbind(TextView title) throws Exception {
        Row old = rows.remove(title);
        if (old == null) return;
        title.removeOnAttachStateChangeListener(attachment);
        // A partial host rebind can leave both labels intact for a different
        // catalog item with the same spelling. Give it back the source text.
        updateTitle(title, old, false);
        updateCredit(old, false);
    }

    private final View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view) {
            Row row = rows.get(view);
            if (row != null) apply((TextView) view, row);
        }
        @Override public void onViewDetachedFromWindow(View view) {}
    };

    void refresh() {
        for (TextView title : new ArrayList<>(rows.keySet())) {
            Row row = rows.get(title);
            if (row != null) apply(title, row);
        }
    }

    private void apply(TextView title, Row row) {
        if (!title.isAttachedToWindow()) return;
        try {
            Object carrier = row.carrier.get(), owner = row.owner.get();
            if (row.item != null && (carrier == null || owner == null || row.item.get(carrier) != owner)) return;
            updateTitle(title, row, true);
            updateCredit(row, true);
        } catch (Exception | LinkageError error) {
            if (++failures <= 10)
                HostRuntime.log("CONTENT_700_METADATA_BIND_FAILED", "stage=" + row.surface + "_refresh cause_class="
                    + error.getClass().getName());
        }
    }

    private void updateTitle(TextView view, Row row, boolean project) throws Exception {
        String original = row.labels[0];
        if (TextUtils.isEmpty(original)) return;
        CharSequence rendered = view.getText();
        CharSequence logical = logicalTitle.getDeclaringClass().isInstance(view)
            ? (CharSequence) logicalTitle.get(view) : null;
        boolean formatted = TextUtils.equals(logical, original)
            || row.lastTitle != null && row.formatted && TextUtils.equals(logical, row.lastTitle);
        if (project) {
            if (!formatted && !TextUtils.equals(rendered, original) && !TextUtils.equals(rendered, row.lastTitle)) return;
        } else if (row.lastTitle == null || !TextUtils.equals(row.lastTitle, formatted ? logical : rendered)) {
            return;
        }
        CharSequence current = formatted ? logical : rendered;
        String next = project ? ContentLanguage700Metadata.project(row.key, 0, original, row.surface) : original;
        if (!TextUtils.equals(current, next)) {
            view.setText(next);
            if (formatted) formatTitle.invoke(null, view, explicit.getBoolean(view), next);
        }
        CharSequence description = view.getContentDescription();
        if (!TextUtils.equals(description, next) && (TextUtils.equals(description, original)
                || row.lastTitle != null && TextUtils.equals(description, row.lastTitle))) {
            view.setContentDescription(next);
        }
        row.lastTitle = TextUtils.equals(next, original) ? null : next;
        row.formatted = formatted;
    }

    private static void updateCredit(Row row, boolean project) {
        TextView view = row.credit.get();
        if (view == null || project && view.getVisibility() != View.VISIBLE) return;
        CharSequence rendered = view.getText();
        boolean owned = row.lastCredit != null && TextUtils.equals(row.lastCredit, rendered);
        if (!project && !owned) return;
        CharSequence original = owned ? row.originalCredit : rendered;
        CharSequence next = project ? credit(original, row) : original;
        if (!TextUtils.equals(rendered, next)) view.setText(next);
        boolean changed = !TextUtils.equals(original, next);
        row.originalCredit = changed ? original : null;
        row.lastCredit = changed ? next : null;
    }

    private static CharSequence credit(CharSequence original, Row row) {
        if (TextUtils.isEmpty(original)) return original;
        String text = original.toString(), complete = projectCredit(row, text);
        if (!text.equals(complete)) return new SpannableStringBuilder(original).replace(0, text.length(), complete);
        // The host combines a name with the media kind, release date or album.
        // Replace only whole named components and retain the original spans.
        Matcher separator = SEPARATOR.matcher(text);
        SpannableStringBuilder changed = null;
        int start = 0, offset = 0;
        while (start < text.length()) {
            boolean more = separator.find();
            int end = more ? separator.start() : text.length();
            String value = text.substring(start, end), next = projectCredit(row, value);
            if (!value.equals(next)) {
                if (changed == null) changed = new SpannableStringBuilder(original);
                changed.replace(start + offset, end + offset, next);
                offset += next.length() - value.length();
            }
            if (!more) break;
            start = separator.end();
        }
        return changed == null ? original : changed;
    }

    private static String projectCredit(Row row, String value) {
        if (value.isEmpty()) return value;
        boolean artist = value.equals(row.labels[1]), album = value.equals(row.labels[2]);
        return artist == album ? value
            : ContentLanguage700Metadata.project(row.key, artist ? 1 : 2, value, row.surface);
    }

    private static final class Row {
        final WeakReference<Object> carrier, owner;
        final WeakReference<TextView> credit;
        final Field item;
        final ContentLanguage700Metadata.Key key;
        final String[] labels;
        final String surface;
        String lastTitle;
        boolean formatted;
        CharSequence originalCredit, lastCredit;

        Row(TextView credit, Object carrier, Field item, Object owner, ContentLanguage700Metadata.Key key,
                String[] labels, String surface) {
            this.credit = new WeakReference<>(credit);
            this.carrier = new WeakReference<>(carrier);
            this.item = item;
            this.owner = new WeakReference<>(owner);
            this.key = key;
            this.labels = labels;
            this.surface = surface;
        }

        boolean same(TextView credit, Object carrier, Object owner, ContentLanguage700Metadata.Key key, String[] labels) {
            return this.credit.get() == credit && this.carrier.get() == carrier && this.owner.get() == owner
                && this.key.equals(key) && Arrays.equals(this.labels, labels);
        }
    }
}
