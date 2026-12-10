package de.robv.android.xposed;
public abstract class XC_MethodHook {
  public XC_MethodHook() {}
  protected void beforeHookedMethod(MethodHookParam p) throws Throwable {}
  protected void afterHookedMethod(MethodHookParam p) throws Throwable {}
  public static final class MethodHookParam { public java.lang.reflect.Member method; public Object thisObject; public Object[] args;
    public Object getResult() { return null; } public void setResult(Object r) {} public Throwable getThrowable() { return null; } public boolean hasThrowable() { return false; }
    public Object getObjectExtra(String k) { return null; } public Object setObjectExtra(String k, Object v) { return null; } }
  public class Unhook {}
}
