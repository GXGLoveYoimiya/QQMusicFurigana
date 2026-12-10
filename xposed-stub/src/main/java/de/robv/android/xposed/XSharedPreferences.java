package de.robv.android.xposed;
public final class XSharedPreferences {
  public XSharedPreferences(String pkg, String name) {}
  public boolean makeWorldReadable() { return false; } public void reload() {} public boolean hasFileChanged() { return false; }
  public java.io.File getFile() { return null; }
  public String getString(String k, String d) { return d; } public boolean getBoolean(String k, boolean d) { return d; } public int getInt(String k, int d) { return d; }
}
