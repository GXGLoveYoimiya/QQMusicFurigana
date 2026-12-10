package de.robv.android.xposed;
public final class XposedHelpers {
  public static Class<?> findClass(String n, ClassLoader l) { return null; }
  public static Class<?> findClassIfExists(String n, ClassLoader l) { return null; }
  public static XC_MethodHook.Unhook findAndHookMethod(Class<?> c, String m, Object... a) { return null; }
  public static XC_MethodHook.Unhook findAndHookMethod(String c, ClassLoader l, String m, Object... a) { return null; }
  public static Object getObjectField(Object o, String f) { return null; }
  public static void setObjectField(Object o, String f, Object v) {}
  public static int getIntField(Object o, String f) { return 0; }
  public static void setIntField(Object o, String f, int v) {}
  public static void setBooleanField(Object o, String f, boolean v) {}
  public static long getLongField(Object o, String f) { return 0; }
  public static void setLongField(Object o, String f, long v) {}
  public static Object callMethod(Object o, String m, Object... a) { return null; }
  public static Object newInstance(Class<?> c, Object... a) { return null; }
}
