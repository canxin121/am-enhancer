package cn.cxits.amenhancer;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.*;
import java.util.concurrent.CancellationException;

/** Synthetic HTTP failures through the production normalizer and continuation adapter. */
public final class ContentLanguageHttpFailureTests {
    private static int checks;
    private static final String PRIVATE_BODY = "DO_NOT_READ_OR_LOG_RESPONSE_BODY";
    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }
    private static Exception normalize(Throwable error) throws Exception {
        Method method = ContentLanguageHostSource.class.getDeclaredMethod("cleanFailure", Throwable.class);
        method.setAccessible(true);
        try { return (Exception) method.invoke(null, error); }
        catch (InvocationTargetException thrown) {
            if (thrown.getCause() instanceof Error) throw (Error) thrown.getCause();
            throw (Exception) thrown.getCause();
        }
    }
    private static void classification(int status, Class<?> expected) throws Exception {
        A8.b raw = new A8.b(status, PRIVATE_BODY);
        Exception result = normalize(raw);
        check(expected.isInstance(result), "raw HTTP " + status + " must map to " + expected.getSimpleName());
        check(result.getCause() == null, "classified exception must not retain raw response body");
        check(result.getMessage() == null || !result.getMessage().contains(PRIVATE_BODY), "body not copied into diagnostic message");
        Exception wrapped = normalize(new InvocationTargetException(raw));
        check(expected.isInstance(wrapped), "reflection-wrapped raw HTTP " + status);
    }
    public static final class SyncFailure {
        private final Exception failure;
        SyncFailure(Exception failure) { this.failure = failure; }
        public Object invoke(Object continuation) throws Exception { throw failure; }
    }
    public static final class ResumedFailure {
        private final Exception failure;
        ResumedFailure(Exception failure) { this.failure = failure; }
        public Object invoke(Object continuation) {
            ((kotlin.coroutines.Continuation) continuation).resumeWith(failure);
            return zg.a.COROUTINE_SUSPENDED;
        }
    }
    private static void awaitFailure(ContentLanguageHostSource source, Object receiver, Class<?> expected) throws Exception {
        Method await = ContentLanguageHostSource.class.getDeclaredMethod("await", Object.class, String.class,
            Class[].class, Object[].class, boolean.class);
        await.setAccessible(true);
        try {
            await.invoke(source, receiver, "invoke", new Class<?>[0], new Object[0], true);
            throw new AssertionError("HTTP failure cannot become a successful response");
        } catch (InvocationTargetException error) {
            check(expected.isInstance(error.getCause()), "production continuation preserves classified HTTP failure");
        }
    }
    public static void main(String[] args) throws Exception {
        classification(401, ContentLanguageHostSource.AuthorizationRequiredException.class);
        classification(403, ContentLanguageHostSource.AuthorizationRequiredException.class);
        classification(404, ContentLanguageHostSource.HttpNotFoundException.class);
        check(!(new ContentLanguageHostSource.ContentMissingException() instanceof ContentLanguageHostSource.HttpNotFoundException),
            "incomplete documents cannot acquire the explicit HTTP 404 marker");
        for (int status : new int[]{400, 408, 410, 429, 500, 503, 599}) classification(status, IOException.class);
        for (int status : new int[]{-1, 0, 200, 399, 600, 999}) {
            A8.b unknown = new A8.b(status, PRIVATE_BODY);
            check(normalize(unknown) == unknown, "invalid/non-error status must not be guessed: " + status);
        }
        Exception sameSimpleName = new fixture.http.b(404);
        check(normalize(sameSimpleName) == sameSimpleName, "unrelated obfuscated b is not an HTTP profile");
        IOException network = new IOException("network unavailable");
        check(normalize(network) == network, "ordinary IO failure preserved");
        CancellationException canceled = new CancellationException();
        check(normalize(canceled) == canceled, "cancellation preserved");
        for (int status : new int[]{401, 403, 404, 500}) {
            Exception legacy = normalize(new com.apple.android.music.model.ServerException(status));
            Class<?> expected = status == 404 ? ContentLanguageHostSource.ContentMissingException.class
                : status == 500 ? IOException.class : ContentLanguageHostSource.AuthorizationRequiredException.class;
            check(expected.isInstance(legacy), "existing named ServerException classification retained");
        }
        // Reuse the synthetic Kotlin ABI, not Apple implementation or real network.
        Field profiles = ContentLanguageHostSource.class.getDeclaredField("PROFILES"); profiles.setAccessible(true);
        Field profile = ContentLanguageHostSource.class.getDeclaredField("profile"); profile.setAccessible(true);
        profile.set(null, Array.get(profiles.get(null), 0));
        ContentLanguageHostSource source = new ContentLanguageHostSource(
            ContentLanguageHttpFailureTests.class.getClassLoader(), "http-fixture", new File(args[0]));
        awaitFailure(source, new SyncFailure(new A8.b(404, PRIVATE_BODY)), ContentLanguageHostSource.ContentMissingException.class);
        awaitFailure(source, new ResumedFailure(new A8.b(404, PRIVATE_BODY)), ContentLanguageHostSource.ContentMissingException.class);
        awaitFailure(source, new ResumedFailure(new A8.b(401, PRIVATE_BODY)), ContentLanguageHostSource.AuthorizationRequiredException.class);
        awaitFailure(source, new ResumedFailure(new A8.b(503, PRIVATE_BODY)), IOException.class);
        check(A8.b.messageReads == 0, "normalization never reads the raw HTTP exception message/body");
        System.out.println("ContentLanguageHttpFailureTests: " + checks + " production normalizer/continuation checks; synthetic HTTP only");
    }
}
