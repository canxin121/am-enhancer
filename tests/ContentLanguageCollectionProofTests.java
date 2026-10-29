package cn.cxits.amenhancer;

import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static cn.cxits.amenhancer.ContentLanguageCollectionProof.*;

/** Pure aggregation regressions. No Apple implementation, Android or device use. */
public final class ContentLanguageCollectionProofTests {
    private static int checks;
    private static final Context CONTEXT = new Context("fixture-account", "fixture-scan", 7, 9);
    private static void equal(Object expected, Object actual, String label) {
        checks++;
        if (!Objects.equals(expected, actual)) throw new AssertionError(label + " expected=" + expected + " actual=" + actual);
    }
    private static void check(boolean value, String label) { equal(true, value, label); }
    private static Throwable throwsType(Class<? extends Throwable> type, Runnable action, String label) {
        checks++;
        try { action.run(); }
        catch (Throwable failure) {
            if (type.isInstance(failure)) return failure;
            throw new AssertionError(label + " wrong failure type", failure);
        }
        throw new AssertionError(label + " did not fail");
    }
    private static Member member(Kind kind, long member, long collection, String catalog,
            Origin origin, boolean preserve, boolean downloaded) {
        return new Member(kind, member, collection, catalog, origin, preserve, downloaded);
    }
    private static Member album(long member, long collection, String catalog) {
        return member(Kind.ALBUM, member, collection, catalog, Origin.EXPLICIT_SUBSCRIPTION, false, false);
    }
    private static ContentLanguageCollectionProof fresh() { return new ContentLanguageCollectionProof(CONTEXT); }
    private static void seal(ContentLanguageCollectionProof value) {
        value.complete(CONTEXT, Scan.LIBRARY); value.complete(CONTEXT, Scan.DOWNLOADS);
    }
    private static Proof proof(ContentLanguageCollectionProof value, long collection) { return value.lookup(CONTEXT, Kind.ALBUM, collection); }
    private static void tainted(Proof proof, Reason reason, String label) {
        check(proof != null, label + " remains inspectable after full scan");
        equal(false, proof.qualified, label + " cannot authorize");
        equal("", proof.catalogId, label + " has no activatable catalog id");
        check(proof.reasons.contains(reason), label + " reports its reason");
    }

    private static void completeAndDeduplicate() {
        ContentLanguageCollectionProof value = fresh();
        value.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        value.add(CONTEXT, Scan.LIBRARY, album(2, 10, "9001"));
        value.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        equal(null, proof(value, 10), "first page cannot publish");
        equal(false, value.complete(CONTEXT, Scan.LIBRARY), "library alone is not complete provenance");
        equal(null, proof(value, 10), "complete library still awaits local download inventory");
        value.add(CONTEXT, Scan.DOWNLOADS, album(1, 10, "9001"));
        equal(true, value.complete(CONTEXT, Scan.DOWNLOADS), "both complete native inventories seal evidence");
        Proof proof = proof(value, 10);
        check(proof.qualified, "consistent explicit subscription collection qualifies");
        equal("9001", proof.catalogId, "uses exact supplied collection identity");
        equal(2, proof.memberCount, "repeated pages and download phase deduplicate member PID");
        check(proof.downloaded, "download inventory membership pins collection metadata");
        equal(Kind.ALBUM, proof.kind, "proof retains resource type");
        equal(10L, proof.collectionPersistentId, "proof retains native collection PID");
        equal(State.COMPLETE, value.state(), "complete state");
        equal(true, value.complete(CONTEXT, Scan.DOWNLOADS), "same completion is idempotent");
        throwsType(UnsupportedOperationException.class, () -> proof.reasons.add(Reason.IMPORTED), "reason set is immutable");
        check(!proof.toString().contains("9001"), "status string excludes catalog identity");
        check(!CONTEXT.toString().contains("fixture-account"), "context string excludes account namespace");

        ContentLanguageCollectionProof downloadsFirst = fresh();
        downloadsFirst.add(CONTEXT, Scan.DOWNLOADS, album(3, 11, "9002"));
        equal(false, downloadsFirst.complete(CONTEXT, Scan.DOWNLOADS), "download-only phase never proves the full collection");
        equal(null, proof(downloadsFirst, 11), "download-first cursor remains unpublished");
        downloadsFirst.add(CONTEXT, Scan.LIBRARY, album(3, 11, "9002"));
        downloadsFirst.complete(CONTEXT, Scan.LIBRARY);
        equal(1, proof(downloadsFirst, 11).memberCount, "download-first order also deduplicates");
        check(proof(downloadsFirst, 11).downloaded, "later library read cannot unpin metadata");

        ContentLanguageCollectionProof empty = fresh(); seal(empty);
        equal(State.COMPLETE, empty.state(), "empty exhausted inventories are valid scans");
        equal(null, proof(empty, 10), "empty scan never fabricates a collection");
    }

    private static void protectiveEvidence() {
        ContentLanguageCollectionProof preserve = fresh();
        preserve.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        preserve.add(CONTEXT, Scan.LIBRARY, member(Kind.ALBUM, 2, 10, "9001", Origin.EXPLICIT_SUBSCRIPTION, true, false));
        preserve.add(CONTEXT, Scan.DOWNLOADS, album(2, 10, "9001"));
        seal(preserve);
        tainted(proof(preserve, 10), Reason.PRESERVED, "one custom-protected sibling");
        check(proof(preserve, 10).downloaded, "protection does not lose download membership");

        ContentLanguageCollectionProof imported = fresh();
        imported.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        imported.add(CONTEXT, Scan.LIBRARY, member(Kind.ALBUM, 2, 10, "9001", Origin.IMPORTED, false, false));
        imported.add(CONTEXT, Scan.DOWNLOADS, album(2, 10, "9001"));
        seal(imported);
        tainted(proof(imported, 10), Reason.IMPORTED, "one imported sibling cannot be overwritten by a clean reread");

        ContentLanguageCollectionProof unknown = fresh();
        unknown.add(CONTEXT, Scan.LIBRARY, member(Kind.ALBUM, 1, 10, "9001", Origin.UNKNOWN, false, false));
        unknown.add(CONTEXT, Scan.DOWNLOADS, album(1, 10, "9001"));
        seal(unknown);
        tainted(proof(unknown, 10), Reason.UNVERIFIED_SOURCE, "normalized or unknown endpoint never upgrades to trusted");

        ContentLanguageCollectionProof nullOrigin = fresh();
        nullOrigin.add(CONTEXT, Scan.LIBRARY, member(Kind.ALBUM, 1, 10, "9001", null, false, false));
        seal(nullOrigin);
        tainted(proof(nullOrigin, 10), Reason.UNVERIFIED_SOURCE, "missing origin is not subscription");

        ContentLanguageCollectionProof pinned = fresh();
        pinned.add(CONTEXT, Scan.LIBRARY, member(Kind.ALBUM, 1, 10, "9001", Origin.EXPLICIT_SUBSCRIPTION, false, true));
        pinned.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        seal(pinned);
        check(proof(pinned, 10).downloaded, "download flag is monotonic across duplicate reads");
    }

    private static void conflictsAndTypes() {
        ContentLanguageCollectionProof conflict = fresh();
        conflict.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        conflict.add(CONTEXT, Scan.LIBRARY, album(2, 10, "9002"));
        seal(conflict);
        tainted(proof(conflict, 10), Reason.CATALOG_CONFLICT, "two releases in one native collection");

        ContentLanguageCollectionProof changed = fresh();
        changed.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        changed.add(CONTEXT, Scan.DOWNLOADS, album(1, 10, "9002"));
        seal(changed);
        tainted(proof(changed, 10), Reason.MEMBER_CONFLICT, "same member catalog changed");
        equal(1, proof(changed, 10).memberCount, "conflicting duplicate does not inflate member count");

        ContentLanguageCollectionProof moved = fresh();
        moved.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        moved.add(CONTEXT, Scan.LIBRARY, album(1, 20, "9002"));
        moved.add(CONTEXT, Scan.DOWNLOADS, album(1, 20, "9002"));
        moved.add(CONTEXT, Scan.DOWNLOADS, album(1, 30, "9003"));
        seal(moved);
        tainted(proof(moved, 10), Reason.MEMBER_CONFLICT, "old group after member movement");
        tainted(proof(moved, 20), Reason.MEMBER_CONFLICT, "new group after member movement");
        tainted(proof(moved, 30), Reason.MEMBER_CONFLICT, "third group cannot hide earlier conflict");
        equal(1, proof(moved, 20).memberCount, "repeated conflicting membership still deduplicates");

        ContentLanguageCollectionProof typed = fresh();
        typed.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        typed.add(CONTEXT, Scan.LIBRARY, member(Kind.ARTIST, 1, 10, "8001", Origin.EXPLICIT_SUBSCRIPTION, false, false));
        seal(typed);
        check(proof(typed, 10).qualified, "album type has its own collection and member namespaces");
        Proof artist = typed.lookup(CONTEXT, Kind.ARTIST, 10);
        check(artist.qualified, "artist type has its own collection and member namespaces");
        equal("8001", artist.catalogId, "artist does not borrow album catalog identity");
        equal("artists", artist.kind.resourceType, "typed output names artist resource explicitly");

        ContentLanguageCollectionProof signed = fresh();
        signed.add(CONTEXT, Scan.LIBRARY, album(Long.MIN_VALUE, -10, "9001"));
        seal(signed);
        check(proof(signed, -10).qualified, "nonzero signed native ID bit patterns are preserved");
    }

    private static void missingEvidence() {
        String[] invalid = {"", null, "i.album", "000", "01", "-1", "1 2", "１２", "123456789012345678901"};
        for (String candidate : invalid) {
            ContentLanguageCollectionProof value = fresh();
            value.add(CONTEXT, Scan.LIBRARY, album(1, 10, candidate));
            value.add(CONTEXT, Scan.DOWNLOADS, album(1, 10, "9001"));
            seal(value);
            tainted(proof(value, 10), candidate == null || candidate.isEmpty() ? Reason.MISSING_CATALOG : Reason.INVALID_CATALOG,
                "invalid catalog evidence remains tainted after valid reread");
        }
        ContentLanguageCollectionProof orphan = fresh();
        orphan.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        orphan.add(CONTEXT, Scan.LIBRARY, album(2, 20, "9002"));
        orphan.add(CONTEXT, Scan.LIBRARY, album(3, 0, "9003"));
        orphan.add(CONTEXT, Scan.LIBRARY, member(Kind.ARTIST, 1, 10, "8001", Origin.EXPLICIT_SUBSCRIPTION, false, false));
        seal(orphan);
        tainted(proof(orphan, 10), Reason.MISSING_COLLECTION, "unassignable album member prevents a false complete clean group");
        tainted(proof(orphan, 20), Reason.MISSING_COLLECTION, "unknown album group cannot be silently dropped");
        check(orphan.lookup(CONTEXT, Kind.ARTIST, 10).qualified, "missing album identity does not contaminate another resource kind");
        equal(null, proof(orphan, 0), "missing collection PID never becomes a collection");

        ContentLanguageCollectionProof missingMember = fresh();
        missingMember.add(CONTEXT, Scan.LIBRARY, album(0, 10, "9001"));
        missingMember.add(CONTEXT, Scan.LIBRARY, album(1, 20, "9002"));
        seal(missingMember);
        tainted(proof(missingMember, 10), Reason.MISSING_MEMBER, "missing member PID prevents trusted deduplication");
        check(proof(missingMember, 20).qualified, "known collection of an invalid member confines that taint");

        StringBuilder longValue = new StringBuilder("fixture-private-value-");
        for (int i = 0; i < 10000; i++) longValue.append('x');
        Member oversized = album(1, 10, longValue.toString());
        check(!oversized.toString().contains("fixture-private-value"), "member diagnostic string never exposes supplied strings");
        ContentLanguageCollectionProof longInput = fresh();
        longInput.add(CONTEXT, Scan.LIBRARY, oversized); seal(longInput);
        tainted(proof(longInput, 10), Reason.INVALID_CATALOG, "oversized supplied identity cannot enter a usable proof");
    }

    private static void namespacesAndLifecycle() {
        ContentLanguageCollectionProof value = fresh();
        value.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001")); seal(value);
        equal(null, value.lookup(new Context("other-account", "fixture-scan", 7, 9), Kind.ALBUM, 10), "account isolation");
        equal(null, value.lookup(new Context("fixture-account", "other-scan", 7, 9), Kind.ALBUM, 10), "job/scan isolation");
        equal(null, value.lookup(new Context("fixture-account", "fixture-scan", 8, 9), Kind.ALBUM, 10), "cloud revision isolation");
        equal(null, value.lookup(new Context("fixture-account", "fixture-scan", 7, 10), Kind.ALBUM, 10), "download revision isolation");
        check(value.lookup(new Context("fixture-account", "fixture-scan", 7, 9), Kind.ALBUM, 10).qualified, "equal context value may revalidate current scan");
        equal(null, value.lookup(null, Kind.ALBUM, 10), "absent current context cannot read proof");
        equal(null, value.lookup(CONTEXT, null, 10), "absent type cannot read proof");

        ContentLanguageCollectionProof stale = fresh();
        stale.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        throwsType(StaleContextException.class, () -> stale.add(new Context("fixture-account", "new-job", 7, 9), Scan.DOWNLOADS, album(2, 10, "9001")), "late result from different job invalidates builder");
        equal(State.INVALIDATED, stale.state(), "stale mutation aborts complete snapshot");
        throwsType(IllegalStateException.class, () -> stale.complete(CONTEXT, Scan.LIBRARY), "old context cannot resurrect invalidated scan");
        equal(null, proof(stale, 10), "invalidated evidence never publishes");

        ContentLanguageCollectionProof changedAtSeal = fresh();
        changedAtSeal.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        throwsType(StaleContextException.class, () -> changedAtSeal.complete(new Context("fixture-account", "fixture-scan", 7, 10), Scan.LIBRARY), "revision change at completion invalidates scan");
        equal(null, proof(changedAtSeal, 10), "revision change cannot activate incomplete data");

        ContentLanguageCollectionProof closed = fresh();
        closed.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001")); closed.complete(CONTEXT, Scan.LIBRARY);
        throwsType(IllegalStateException.class, () -> closed.add(CONTEXT, Scan.LIBRARY, album(2, 10, "9001")), "completed phase cannot receive a later page");
        equal(State.INVALIDATED, closed.state(), "late page withdraws closed phase");

        ContentLanguageCollectionProof afterComplete = fresh();
        afterComplete.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001")); seal(afterComplete);
        throwsType(IllegalStateException.class, () -> afterComplete.add(CONTEXT, Scan.DOWNLOADS, album(2, 10, "9001")), "late member cannot mutate a published scan");
        equal(null, proof(afterComplete, 10), "late mutation invalidates future proof reads");

        ContentLanguageCollectionProof cancelled = fresh();
        cancelled.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001")); seal(cancelled); cancelled.cancel();
        equal(State.CANCELLED, cancelled.state(), "explicit cancellation retained");
        equal(null, proof(cancelled, 10), "cancellation withdraws completed evidence");
        throwsType(IllegalStateException.class, () -> cancelled.complete(CONTEXT, Scan.LIBRARY), "cancelled job cannot be completed by late continuation");

        throwsType(IllegalArgumentException.class, () -> new Context("", "scan", 1, 2), "empty account not accepted");
        throwsType(IllegalArgumentException.class, () -> new Context("account", "bad\nscan", 1, 2), "control characters not retained in context");
        throwsType(IllegalArgumentException.class, () -> new Limits(100001, 1, 1), "hard member bound cannot be bypassed");
    }

    private static void limits() {
        ContentLanguageCollectionProof members = new ContentLanguageCollectionProof(CONTEXT, new Limits(1, 5, 20));
        members.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        throwsType(LimitException.class, () -> members.add(CONTEXT, Scan.LIBRARY, album(2, 10, "9001")), "distinct member limit");
        equal(State.INVALIDATED, members.state(), "member limit cannot leave a publishable partial scan");
        equal(null, proof(members, 10), "over-limit partial group unavailable");

        ContentLanguageCollectionProof groups = new ContentLanguageCollectionProof(CONTEXT, new Limits(5, 1, 20));
        groups.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        throwsType(LimitException.class, () -> groups.add(CONTEXT, Scan.LIBRARY, album(2, 20, "9002")), "collection limit");
        equal(null, proof(groups, 10), "group limit does not keep a silently truncated proof");

        ContentLanguageCollectionProof associations = new ContentLanguageCollectionProof(CONTEXT, new Limits(2, 5, 20));
        associations.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        associations.add(CONTEXT, Scan.LIBRARY, album(1, 20, "9002"));
        throwsType(LimitException.class, () -> associations.add(CONTEXT, Scan.LIBRARY, album(1, 30, "9003")), "one member cannot grow unlimited conflicting group sets");

        ContentLanguageCollectionProof observations = new ContentLanguageCollectionProof(CONTEXT, new Limits(5, 5, 2));
        observations.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        observations.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001"));
        throwsType(LimitException.class, () -> observations.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001")), "duplicate input work remains bounded");

        ContentLanguageCollectionProof badInput = fresh();
        throwsType(IllegalArgumentException.class, () -> badInput.add(CONTEXT, null, album(1, 10, "9001")), "unknown scan cannot contribute evidence");
        equal(State.INVALIDATED, badInput.state(), "malformed phase fails closed");
    }

    private static void controlledCompletion() throws Exception {
        ContentLanguageCollectionProof value = fresh();
        value.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001")); value.complete(CONTEXT, Scan.LIBRARY);
        CountDownLatch waiting = new CountDownLatch(1), release = new CountDownLatch(1), done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                waiting.countDown();
                if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("download fixture gate timed out");
                value.add(CONTEXT, Scan.DOWNLOADS, album(1, 10, "9001"));
                value.complete(CONTEXT, Scan.DOWNLOADS);
            } catch (Throwable error) { failure.set(error); }
            finally { done.countDown(); }
        });
        worker.start();
        check(waiting.await(3, TimeUnit.SECONDS), "controlled worker reached its real completion gate");
        equal(null, proof(value, 10), "concurrent lookup cannot observe partial scan");
        release.countDown();
        check(done.await(3, TimeUnit.SECONDS), "controlled native completion returned");
        equal(null, failure.get(), "completion worker did not fail");
        check(proof(value, 10).qualified, "atomic complete publication is visible");
        equal(1, proof(value, 10).memberCount, "concurrent download copy remains a single member");

        ContentLanguageCollectionProof cancelled = fresh();
        cancelled.add(CONTEXT, Scan.LIBRARY, album(1, 10, "9001")); cancelled.complete(CONTEXT, Scan.LIBRARY);
        CountDownLatch staleRelease = new CountDownLatch(1), staleDone = new CountDownLatch(1);
        AtomicReference<Throwable> rejected = new AtomicReference<>();
        Thread late = new Thread(() -> {
            try {
                if (!staleRelease.await(3, TimeUnit.SECONDS)) throw new AssertionError("stale completion fixture gate timed out");
                cancelled.complete(CONTEXT, Scan.DOWNLOADS);
            } catch (Throwable error) { rejected.set(error); }
            finally { staleDone.countDown(); }
        });
        late.start(); cancelled.cancel(); staleRelease.countDown();
        check(staleDone.await(3, TimeUnit.SECONDS), "late completion returned after cancellation");
        check(rejected.get() instanceof IllegalStateException, "late completion rejected rather than reviving cancelled scan");
        equal(null, proof(cancelled, 10), "cancelled asynchronous result cannot publish collection proof");
    }

    public static void main(String[] args) throws Exception {
        completeAndDeduplicate();
        protectiveEvidence();
        conflictsAndTypes();
        missingEvidence();
        namespacesAndLifecycle();
        limits();
        controlledCompletion();
        System.out.println(checks + " collection provenance aggregation assertions passed; host inventory mapping and displayed language NOT tested");
    }
}
