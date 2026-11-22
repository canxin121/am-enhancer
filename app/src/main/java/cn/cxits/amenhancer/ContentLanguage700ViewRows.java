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
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Function;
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
        bind(title, credit, carrier, item, owner, key, labels, surface, 0, null, false, null);
    }

    void bindHome(TextView title, TextView credit, Object binding, ContentLanguage700Metadata.Key key, String[] labels,
            String surface, boolean heading, ContentLanguage700HomeText localText) throws Exception {
        bind(title, credit, binding, null, null, key, labels, surface, 0, null, heading, localText);
    }

    void bindDescription(TextView view, Object binding, ContentLanguage700Metadata.Key key, String[] labels,
            String surface, Function<String, CharSequence> renderer) throws Exception {
        bind(view, null, binding, null, null, key, labels, surface,
            ContentLanguage700CatalogSource.DESCRIPTION, renderer, false, null);
    }

    void descriptionLaidOut(TextView view, CharSequence fullText) {
        Row row = rows.get(view);
        if (row == null || row.field != ContentLanguage700CatalogSource.DESCRIPTION || fullText == null) return;
        row.fullDescription = fullText.toString();
        row.displayedDescription = view.getText().toString();
    }

    private void bind(TextView title, TextView credit, Object carrier, Field item, Object owner,
            ContentLanguage700Metadata.Key key, String[] labels, String surface, int field,
            Function<String, CharSequence> renderer, boolean heading, ContentLanguage700HomeText localText) throws Exception {
        if (title == null) return;
        Row row = rows.get(title);
        if (row != null && !row.same(credit, carrier, owner, key, labels, field, renderer, heading, localText)) {
            unbind(title);
            row = null;
        }
        if (key == null && localText == null) return;
        if (row == null) {
            row = new Row(credit, carrier, item, owner, key, labels, surface, field, renderer, heading, localText);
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
        if (TextUtils.isEmpty(row.original)) return;
        CharSequence rendered = view.getText();
        if (row.heading && row.headingText == null) {
            if (!matchesHeading(rendered, row.labels[0])) return;
            row.headingText = new SpannableStringBuilder(rendered);
        }
        CharSequence original = row.heading ? row.headingText : row.original;
        CharSequence logical = row.field == 0 && !row.heading && logicalTitle.getDeclaringClass().isInstance(view)
            ? (CharSequence) logicalTitle.get(view) : null;
        boolean formatted = TextUtils.equals(logical, original)
            || row.lastTitle != null && row.formatted && TextUtils.equals(logical, row.lastTitle);
        CharSequence current = formatted ? logical : rendered;
        if (row.fullDescription != null && TextUtils.equals(rendered, row.displayedDescription))
            current = row.fullDescription;
        if (project) {
            if (!TextUtils.equals(current, original) && !TextUtils.equals(current, row.lastTitle)) return;
        } else if (row.lastTitle == null || !TextUtils.equals(row.lastTitle, current)) {
            return;
        }
        String source = row.labels[row.field];
        String value = source;
        if (project) value = row.localText == null ? ContentLanguage700Metadata.project(row.key, row.field, source, row.surface)
            : row.localText.project(ContentLanguage700Metadata.selectedLanguage());
        CharSequence next = source.equals(value) ? original : row.render(value);
        if (row.heading && !source.equals(value))
            next = new SpannableStringBuilder(original).replace(0, source.length(), value);
        if (!TextUtils.equals(current, next)) {
            view.setText(next);
            if (formatted) formatTitle.invoke(null, view, explicit.getBoolean(view), next);
        }
        CharSequence description = view.getContentDescription();
        if (row.heading && current != null && description != null && description.toString().startsWith(current + " ")
                && !TextUtils.equals(current, next)) {
            view.setContentDescription(new SpannableStringBuilder(description).replace(0, current.length(), next));
        } else if (!TextUtils.equals(description, next) && (TextUtils.equals(description, original)
                || row.lastTitle != null && TextUtils.equals(description, row.lastTitle))) {
            view.setContentDescription(next);
        }
        row.lastTitle = TextUtils.equals(next, original) ? null : next.toString();
        row.formatted = formatted;
    }

    private static boolean matchesHeading(CharSequence rendered, String source) {
        if (rendered == null || !rendered.toString().startsWith(source)) return false;
        for (int i = source.length(); i < rendered.length(); ++i)
            if (!Character.isSpaceChar(rendered.charAt(i))) return false;
        return true;
    }

    private static void updateCredit(Row row, boolean project) {
        TextView view = row.credit.get();
        if (view == null || row.key == null || project && view.getVisibility() != View.VISIBLE) return;
        CharSequence rendered = view.getText();
        boolean owned = row.lastCredit != null && TextUtils.equals(row.lastCredit, rendered);
        if (!project && !owned) return;
        CharSequence original = owned ? row.originalCredit : rendered;
        CharSequence next = project ? projectCredit(original, row.key, row.labels, row.surface) : original;
        if (!TextUtils.equals(rendered, next)) view.setText(next);
        boolean changed = !TextUtils.equals(original, next);
        row.originalCredit = changed ? original : null;
        row.lastCredit = changed ? next : null;
    }

    static CharSequence projectCredit(CharSequence original, ContentLanguage700Metadata.Key key,
            String[] labels, String surface) {
        if (TextUtils.isEmpty(original)) return original;
        String text = original.toString(), complete = projectCreditComponent(text, key, labels, surface);
        if (!text.equals(complete)) return new SpannableStringBuilder(original).replace(0, text.length(), complete);
        // The host combines a name with the media kind, release date or album.
        // Replace only whole named components and retain the original spans.
        Matcher separator = SEPARATOR.matcher(text);
        SpannableStringBuilder changed = null;
        int start = 0, offset = 0;
        while (start < text.length()) {
            boolean more = separator.find();
            int end = more ? separator.start() : text.length();
            String value = text.substring(start, end), next = projectCreditComponent(value, key, labels, surface);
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

    private static String projectCreditComponent(String value, ContentLanguage700Metadata.Key key,
            String[] labels, String surface) {
        if (value.isEmpty()) return value;
        boolean artist = value.equals(labels[1]), album = value.equals(labels[2]);
        return artist == album ? value
            : ContentLanguage700Metadata.project(key, artist ? 1 : 2, value, surface);
    }

    private static final class Row {
        final WeakReference<Object> carrier, owner;
        final WeakReference<TextView> credit;
        final Field item;
        final ContentLanguage700Metadata.Key key;
        final String[] labels;
        final String surface;
        final int field;
        final Function<String, CharSequence> renderer;
        final CharSequence original;
        final boolean heading;
        final ContentLanguage700HomeText localText;
        CharSequence headingText;
        String lastTitle;
        boolean formatted;
        String fullDescription, displayedDescription;
        CharSequence originalCredit, lastCredit;

        Row(TextView credit, Object carrier, Field item, Object owner, ContentLanguage700Metadata.Key key,
                String[] labels, String surface, int field, Function<String, CharSequence> renderer, boolean heading,
                ContentLanguage700HomeText localText) {
            this.credit = new WeakReference<>(credit);
            this.carrier = new WeakReference<>(carrier);
            this.item = item;
            this.owner = new WeakReference<>(owner);
            this.key = key;
            this.labels = labels;
            this.surface = surface;
            this.field = field;
            this.renderer = renderer;
            this.heading = heading;
            this.localText = localText;
            original = render(labels[field]);
        }

        CharSequence render(String text) {
            return renderer == null || TextUtils.isEmpty(text) ? text : renderer.apply(text);
        }

        boolean same(TextView credit, Object carrier, Object owner, ContentLanguage700Metadata.Key key, String[] labels,
                int field, Function<String, CharSequence> renderer, boolean heading, ContentLanguage700HomeText localText) {
            return this.credit.get() == credit && this.carrier.get() == carrier && this.owner.get() == owner
                && this.field == field && this.renderer == renderer && this.heading == heading
                && this.localText == localText && Objects.equals(this.key, key) && Arrays.equals(this.labels, labels);
        }
    }
}
