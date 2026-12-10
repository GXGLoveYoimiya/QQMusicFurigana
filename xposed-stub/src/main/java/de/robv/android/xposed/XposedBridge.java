package de.robv.android.xposed;
public final class XposedBridge {
  public static void log(String s) {} public static void log(Throwable t) {}
  public static java.util.Set<XC_MethodHook.Unhook> hookAllMethods(Class<?> c, String m, XC_MethodHook h) { return null; }
  public static java.util.Set<XC_MethodHook.Unhook> hookAllConstructors(Class<?> c, XC_MethodHook h) { return null; }
  public static XC_MethodHook.Unhook hookMethod(java.lang.reflect.Member m, XC_MethodHook h) { return null; }
}
