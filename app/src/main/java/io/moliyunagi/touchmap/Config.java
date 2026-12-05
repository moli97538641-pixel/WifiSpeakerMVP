package io.moliyunagi.touchmap;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Point;
import android.view.*;
final class Config {
 final SharedPreferences p;final Context c;
 Config(Context c){this.c=c;p=c.getSharedPreferences("mapping",0);}
 String prefix(){return c.getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE?"land_":"port_";}
 float get(String key,float def){return p.getFloat(prefix()+key,def);}
 void set(String key,float v){p.edit().putFloat(prefix()+key,v).apply();}
 void point(boolean target,float x,float y){String s=prefix()+(target?"target":"key");p.edit().putFloat(s+"x",clamp(x)).putFloat(s+"y",clamp(y)).apply();}
 boolean configured(){return p.contains(prefix()+"targetx")&&p.contains(prefix()+"targety");}
 static float clamp(float v){return Math.max(0f,Math.min(1f,v));}
 Point screen(){Point p=new Point();((WindowManager)c.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRealSize(p);return p;}
 int dp(float v){return Math.round(v*c.getResources().getDisplayMetrics().density);}
}
