package com.example.examplemod.client.map;
import java.nio.file.*;
import java.io.*;
import java.util.Properties;
public final class MinimapPreferences {
 public boolean enabled=true,cities=true,projects=true;
 public boolean inertia=true,smoothTerrain=false,reducedMotion=false;
 public boolean smoothMinimap=true;
 public boolean cityBorders=true,estateBorders=true,stateBorders=true,arrivalNotices=true;
 public boolean contextHints=true;
 public boolean battleSounds=true;
 private boolean explicitMotion;
 public void importReducedMotion(boolean legacyReduced) {
  if (!explicitMotion && legacyReduced) setReducedMotion(true);
 }
 public void setReducedMotion(boolean reduced) { explicitMotion=true;reducedMotion=reduced;save(); }
 public int size=124,corner=0;public double zoom=.5;public int opacity=85;
 private final Path file;
 public MinimapPreferences(Path file){this.file=file;try(var in=Files.newInputStream(file)){Properties p=new Properties();p.load(in);
 contextHints=Boolean.parseBoolean(p.getProperty("atlasHints","true"));
 battleSounds=Boolean.parseBoolean(p.getProperty("battleSounds","true"));
 inertia=Boolean.parseBoolean(p.getProperty("inertia","true"));
 smoothTerrain=Boolean.parseBoolean(p.getProperty("smoothTerrain","false"));
 smoothMinimap=Boolean.parseBoolean(p.getProperty("smoothMinimap","true"));
 cityBorders=Boolean.parseBoolean(p.getProperty("cityBorders","true"));
 estateBorders=Boolean.parseBoolean(p.getProperty("estateBorders","true"));
 stateBorders=Boolean.parseBoolean(p.getProperty("stateBorders","true"));
 arrivalNotices=Boolean.parseBoolean(p.getProperty("arrivalNotices","true"));
 explicitMotion=p.containsKey("reducedMotion");reducedMotion=Boolean.parseBoolean(p.getProperty("reducedMotion","false"));
 enabled=Boolean.parseBoolean(p.getProperty("enabled","true"));cities=Boolean.parseBoolean(p.getProperty("cities","true"));projects=Boolean.parseBoolean(p.getProperty("projects","true"));size=Math.clamp(Integer.parseInt(p.getProperty("size","124")),96,160);corner=Math.clamp(Integer.parseInt(p.getProperty("corner","0")),0,1);zoom=Math.clamp(Double.parseDouble(p.getProperty("zoom","0.5")),.125,2);if(!Double.isFinite(zoom))zoom=.5;opacity=Math.clamp(Integer.parseInt(p.getProperty("opacity","85")),40,100);}catch(IOException|IllegalArgumentException ignored){}}
 public void save(){
  Properties p=new Properties();
  p.setProperty("atlasHints",Boolean.toString(contextHints));
  p.setProperty("battleSounds",Boolean.toString(battleSounds));
  p.setProperty("inertia",Boolean.toString(inertia));
  p.setProperty("smoothTerrain",Boolean.toString(smoothTerrain));
  p.setProperty("smoothMinimap",Boolean.toString(smoothMinimap));
  p.setProperty("cityBorders",Boolean.toString(cityBorders));
  p.setProperty("estateBorders",Boolean.toString(estateBorders));
  p.setProperty("stateBorders",Boolean.toString(stateBorders));
  p.setProperty("arrivalNotices",Boolean.toString(arrivalNotices));
  if(explicitMotion)p.setProperty("reducedMotion",Boolean.toString(reducedMotion));
  p.setProperty("enabled",""+enabled);p.setProperty("cities",""+cities);p.setProperty("projects",""+projects);
  p.setProperty("size",""+size);p.setProperty("corner",""+corner);p.setProperty("zoom",""+zoom);
  p.setProperty("opacity",""+opacity);
  try{Files.createDirectories(file.getParent());try(var out=Files.newOutputStream(file)){p.store(out,"CCEC minimap");}}
  catch(IOException ignored){}
 }
}
