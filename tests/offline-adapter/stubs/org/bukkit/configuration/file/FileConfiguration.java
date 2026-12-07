package org.bukkit.configuration.file;
import java.util.HashMap;
import java.util.Map;
public class FileConfiguration {
 private final Map<String,Object> data = new HashMap<>();
 public boolean contains(String s,boolean ignoreDefault){return data.containsKey(s);}
 public Object get(String s){return data.get(s);}
 public void set(String s,Object v){if(v==null){data.remove(s);data.keySet().removeIf(k->k.startsWith(s+"."));}else data.put(s,v);}
 public FileConfigurationOptions options(){return new FileConfigurationOptions();}
 public int getInt(String s,int d){return data.get(s) instanceof Number n?n.intValue():d;}
 public double getDouble(String s,double d){return data.get(s) instanceof Number n?n.doubleValue():d;}
 public boolean getBoolean(String s,boolean d){return data.get(s) instanceof Boolean b?b:d;}
}
