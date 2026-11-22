package de.robv.android.xposed;

/** Test-only API shape. The archived APK checks register callbacks without running them. */
public abstract class XC_MethodHook {
    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}
    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}

    public final class Unhook {}

    public static final class MethodHookParam {
        public Object thisObject;
        public Object[] args;

        public boolean hasThrowable() { throw new UnsupportedOperationException(); }
        public Object getResult() { throw new UnsupportedOperationException(); }
        public void setResult(Object result) { throw new UnsupportedOperationException(); }
        public Object getObjectExtra(String key) { throw new UnsupportedOperationException(); }
        public void setObjectExtra(String key, Object value) { throw new UnsupportedOperationException(); }
    }
}
