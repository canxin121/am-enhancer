package cn.cxits.amenhancer;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bounded, module-owned provenance aggregation; no Android, I/O or display text.
 *
 * Callers must supply audited native member/collection identities and the raw
 * origin evidence, not a Java playback endpoint normalized by host fallback.
 * A completed result is evidence for later source/baseline checks, not permission
 * to replace names, grant a cloud alias, or borrow another release's metadata.
 * Current account/job/policy guards still run before fetching or publishing.
 */
final class ContentLanguageCollectionProof {
    enum Kind {
        ALBUM("albums"), ARTIST("artists");
        final String resourceType;
        Kind(String resourceType) { this.resourceType = resourceType; }
    }
    enum Scan { LIBRARY, DOWNLOADS }
    enum Origin { EXPLICIT_SUBSCRIPTION, IMPORTED, UNKNOWN }
    enum State { SCANNING, COMPLETE, INVALIDATED, CANCELLED }
    enum Reason {
        PRESERVED, IMPORTED, UNVERIFIED_SOURCE, MISSING_MEMBER,
        MISSING_COLLECTION, MISSING_CATALOG, INVALID_CATALOG,
        CATALOG_CONFLICT, MEMBER_CONFLICT
    }

    /** The opaque account namespace and unique scan token never enter diagnostics. */
    static final class Context {
        private final String accountNamespace, scanToken;
        private final int cloudRevision, downloadRevision;
        Context(String accountNamespace, String scanToken, int cloudRevision, int downloadRevision) {
            if (!opaque(accountNamespace) || !opaque(scanToken))
                throw new IllegalArgumentException("Invalid collection proof context");
            this.accountNamespace = accountNamespace; this.scanToken = scanToken;
            this.cloudRevision = cloudRevision; this.downloadRevision = downloadRevision;
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Context)) return false;
            Context context = (Context) other;
            return accountNamespace.equals(context.accountNamespace) && scanToken.equals(context.scanToken)
                && cloudRevision == context.cloudRevision && downloadRevision == context.downloadRevision;
        }
        @Override public int hashCode() { return Objects.hash(accountNamespace, scanToken, cloudRevision, downloadRevision); }
        @Override public String toString() { return "CollectionProofContext"; }
    }

    static final class Limits {
        static final Limits DEFAULT = new Limits(100000, 100000, 400000);
        final int members, collections, observations;
        Limits(int members, int collections, int observations) {
            if (members < 1 || members > 100000 || collections < 1 || collections > 100000
                    || observations < 1 || observations > 400000)
                throw new IllegalArgumentException("Invalid collection proof limits");
            this.members = members; this.collections = collections; this.observations = observations;
        }
    }
    static final class LimitException extends IllegalStateException {
        LimitException() { super("Collection proof limit reached; scan is incomplete"); }
    }
    static final class StaleContextException extends IllegalStateException {
        StaleContextException() { super("Collection proof context changed; scan is incomplete"); }
    }

    static final class Member {
        private final Kind kind;
        private final long memberPersistentId, collectionPersistentId;
        private final String catalogId;
        private final boolean missingCatalog, invalidCatalog, preserveOriginal, downloaded;
        private final Origin origin;
        Member(Kind kind, long memberPersistentId, long collectionPersistentId, String catalogId,
                Origin origin, boolean preserveOriginal, boolean downloaded) {
            if (kind == null) throw new IllegalArgumentException("Missing collection kind");
            this.kind = kind; this.memberPersistentId = memberPersistentId;
            this.collectionPersistentId = collectionPersistentId;
            missingCatalog = catalogId == null || catalogId.isEmpty();
            invalidCatalog = !missingCatalog && !catalog(catalogId);
            // Invalid or oversized input is not retained, even in an invalid proof.
            this.catalogId = missingCatalog || invalidCatalog ? "" : catalogId;
            this.origin = origin == null ? Origin.UNKNOWN : origin;
            this.preserveOriginal = preserveOriginal; this.downloaded = downloaded;
        }
        @Override public String toString() { return "CollectionMemberEvidence"; }
    }

    /** No text fields or source aliases. A tainted proof has an empty catalogId. */
    static final class Proof {
        final Kind kind;
        final long collectionPersistentId;
        final String catalogId;
        final int memberCount;
        final boolean downloaded, qualified;
        final Set<Reason> reasons;
        private Proof(Kind kind, long collectionPersistentId, String catalogId, int memberCount,
                boolean downloaded, EnumSet<Reason> reasons) {
            this.kind = kind; this.collectionPersistentId = collectionPersistentId;
            this.memberCount = memberCount; this.downloaded = downloaded;
            this.reasons = Collections.unmodifiableSet(reasons.clone());
            qualified = reasons.isEmpty() && memberCount > 0 && catalog(catalogId);
            this.catalogId = qualified ? catalogId : "";
        }
        @Override public String toString() {
            return "CollectionProof{kind=" + kind + ",members=" + memberCount
                + ",downloaded=" + downloaded + ",qualified=" + qualified + "}";
        }
    }

    private static final class TypedId {
        final Kind kind; final long persistentId;
        TypedId(Kind kind, long persistentId) { this.kind = kind; this.persistentId = persistentId; }
        @Override public boolean equals(Object other) {
            if (!(other instanceof TypedId)) return false;
            TypedId key = (TypedId) other;
            return kind == key.kind && persistentId == key.persistentId;
        }
        @Override public int hashCode() { return 31 * kind.hashCode() + Long.hashCode(persistentId); }
    }
    private static final class Seen {
        final long collectionPersistentId; final String catalogId;
        Seen(Member member) { collectionPersistentId = member.collectionPersistentId; catalogId = member.catalogId; }
    }
    private static final class Group {
        String catalogId = "";
        boolean downloaded;
        final Set<Long> members = new HashSet<>();
        final EnumSet<Reason> reasons = EnumSet.noneOf(Reason.class);
    }

    private final Context context;
    private final Limits limits;
    private final Map<TypedId, Seen> members = new HashMap<>();
    private final Map<TypedId, Group> groups = new HashMap<>();
    private final EnumMap<Kind, EnumSet<Reason>> unresolved = new EnumMap<>(Kind.class);
    private final EnumSet<Scan> completed = EnumSet.noneOf(Scan.class);
    private State state = State.SCANNING;
    private int observations, associations;

    ContentLanguageCollectionProof(Context context) { this(context, Limits.DEFAULT); }
    ContentLanguageCollectionProof(Context context, Limits limits) {
        if (context == null || limits == null) throw new IllegalArgumentException("Missing collection proof configuration");
        this.context = context; this.limits = limits;
        for (Kind kind : Kind.values()) unresolved.put(kind, EnumSet.noneOf(Reason.class));
    }

    /**
     * Safe to repeat the same member across pages and the two native inventories.
     * A move/conflict taints both the old group and every newly observed group.
     * Nonzero signed long IDs retain the host's unsigned native bit pattern.
     */
    synchronized void add(Context current, Scan scan, Member member) {
        requireContext(current);
        if (scan == null || member == null) {
            invalidate(); throw new IllegalArgumentException("Missing collection proof input");
        }
        if (state != State.SCANNING || completed.contains(scan)) {
            invalidate(); throw new IllegalStateException("Collection proof scan phase already closed");
        }
        if (observations >= limits.observations) failLimit();
        observations++;

        Group group = member.collectionPersistentId == 0 ? null
            : group(new TypedId(member.kind, member.collectionPersistentId));
        EnumSet<Reason> reasons = group == null ? unresolved.get(member.kind) : group.reasons;
        if (group == null) reasons.add(Reason.MISSING_COLLECTION);
        if (member.memberPersistentId == 0) reasons.add(Reason.MISSING_MEMBER);
        if (member.missingCatalog) reasons.add(Reason.MISSING_CATALOG);
        if (member.invalidCatalog) reasons.add(Reason.INVALID_CATALOG);
        if (member.preserveOriginal) reasons.add(Reason.PRESERVED);
        if (member.origin == Origin.IMPORTED) reasons.add(Reason.IMPORTED);
        if (member.origin == Origin.UNKNOWN) reasons.add(Reason.UNVERIFIED_SOURCE);
        if (group != null) {
            group.downloaded |= member.downloaded || scan == Scan.DOWNLOADS;
            if (!member.catalogId.isEmpty()) {
                if (group.catalogId.isEmpty()) group.catalogId = member.catalogId;
                else if (!group.catalogId.equals(member.catalogId)) reasons.add(Reason.CATALOG_CONFLICT);
            }
        }
        if (member.memberPersistentId == 0) return;

        TypedId memberKey = new TypedId(member.kind, member.memberPersistentId);
        Seen previous = members.get(memberKey);
        if (previous == null) {
            if (members.size() >= limits.members) failLimit();
            members.put(memberKey, new Seen(member));
        } else if (previous.collectionPersistentId != member.collectionPersistentId
                || (!previous.catalogId.isEmpty() && !member.catalogId.isEmpty()
                    && !previous.catalogId.equals(member.catalogId))) {
            reasons.add(Reason.MEMBER_CONFLICT);
            Group prior = groups.get(new TypedId(member.kind, previous.collectionPersistentId));
            if (prior != null) prior.reasons.add(Reason.MEMBER_CONFLICT);
        }
        if (group != null && !group.members.contains(member.memberPersistentId)) {
            // Bound all distinct member-to-group associations, including conflicts.
            if (associations >= limits.members) failLimit();
            group.members.add(member.memberPersistentId); associations++;
        }
    }

    /** Called only at an audited exhausted native cursor, never after one page. */
    synchronized boolean complete(Context current, Scan scan) {
        requireContext(current);
        if (scan == null) { invalidate(); throw new IllegalArgumentException("Missing completed scan"); }
        if (state == State.INVALIDATED || state == State.CANCELLED)
            throw new IllegalStateException("Collection proof scan is no longer valid");
        completed.add(scan);
        if (completed.size() == Scan.values().length) state = State.COMPLETE;
        return state == State.COMPLETE;
    }

    /** Incomplete, cancelled, over-limit, or another context never yields a proof. */
    synchronized Proof lookup(Context current, Kind kind, long collectionPersistentId) {
        if (state != State.COMPLETE || !context.equals(current) || kind == null || collectionPersistentId == 0) return null;
        Group group = groups.get(new TypedId(kind, collectionPersistentId));
        if (group == null) return null;
        EnumSet<Reason> reasons = group.reasons.clone();
        reasons.addAll(unresolved.get(kind));
        if (group.members.isEmpty()) reasons.add(Reason.MISSING_MEMBER);
        return new Proof(kind, collectionPersistentId, group.catalogId, group.members.size(), group.downloaded, reasons);
    }

    synchronized State state() { return state; }
    synchronized void cancel() { clear(); state = State.CANCELLED; }

    private Group group(TypedId key) {
        Group group = groups.get(key);
        if (group == null) {
            if (groups.size() >= limits.collections) failLimit();
            group = new Group(); groups.put(key, group);
        }
        return group;
    }
    private void requireContext(Context current) {
        if (!context.equals(current)) { invalidate(); throw new StaleContextException(); }
    }
    private void failLimit() { invalidate(); throw new LimitException(); }
    private void invalidate() { clear(); state = State.INVALIDATED; }
    private void clear() {
        members.clear(); groups.clear(); completed.clear();
        for (EnumSet<Reason> reasons : unresolved.values()) reasons.clear();
    }
    private static boolean opaque(String value) {
        if (value == null || value.isEmpty() || value.length() > 256) return false;
        for (int i = 0; i < value.length(); i++) if (Character.isISOControl(value.charAt(i))) return false;
        return true;
    }
    private static boolean catalog(String value) {
        if (value == null || value.isEmpty() || value.length() > 20 || value.charAt(0) == '0') return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i); if (c < '0' || c > '9') return false;
        }
        return true;
    }
}
