package de.robv.android.xposed;

/** Compile-time stub of the Xposed API. */
public abstract class XC_MethodReplacement extends XC_MethodHook {

    public XC_MethodReplacement() {
    }

    public XC_MethodReplacement(int priority) {
    }

    @Override
    protected final void beforeHookedMethod(MethodHookParam param) throws Throwable {
        try {
            param.setResult(replaceHookedMethod(param));
        } catch (Throwable t) {
            param.setThrowable(t);
        }
    }

    protected abstract Object replaceHookedMethod(MethodHookParam param) throws Throwable;
}
