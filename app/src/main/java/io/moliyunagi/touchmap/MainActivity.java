package io.moliyunagi.touchmap;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import rikka.shizuku.Shizuku;

public final class MainActivity extends Activity {
 Config cfg;TextView status,orient,sizeText,alphaText;SeekBar size,alpha;boolean loading;
 final Shizuku.OnRequestPermissionResultListener permission=(code,result)->runOnUiThread(()->{refresh();if(result==PackageManager.PERMISSION_GRANTED)Toast.makeText(this,"Shizuku 已授权",0).show();});
 final Shizuku.OnBinderReceivedListener received=()->runOnUiThread(this::refresh);
 final Shizuku.OnBinderDeadListener dead=()->runOnUiThread(this::refresh);
 @Override public void onCreate(Bundle b){super.onCreate(b);cfg=new Config(this);
  ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(cfg.dp(20),cfg.dp(18),cfg.dp(20),cfg.dp(24));scroll.addView(root);setContentView(scroll);
  TextView title=new TextView(this);title.setText("触控映射");title.setTextSize(28);title.setTextColor(0xff172331);root.addView(title);
  status=label(root,"");orient=label(root,"");
  button(root,"授权 Shizuku",()->{if(!Shizuku.pingBinder()){toast("请先启动 Shizuku");return;}if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED)Shizuku.requestPermission(1);else toast("已授权");});
  button(root,"授予悬浮窗权限",()->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()))));
  button(root,"设置被点击位置",()->start("target",true));button(root,"设置悬浮按键位置",()->start("key",true));
  sizeText=label(root,"");size=slider(root,96,(v)->{cfg.set("size",24+v);updateLabels();reload();});
  alphaText=label(root,"");alpha=slider(root,90,(v)->{cfg.set("alpha",10+v);updateLabels();reload();});
  button(root,"启动悬浮映射",()->start("show",true));
  button(root,"打开悬浮设置",()->start("settings",true));
  button(root,"停止映射",()->{cfg.p.edit().putBoolean(OverlayService.RESUME,false).commit();stopService(new Intent(this,OverlayService.class));refresh();});
  button(root,"后台运行设置",()->{try{PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);if(pm.isIgnoringBatteryOptimizations(getPackageName()))startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));else startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName())));}catch(Exception e){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}});
  label(root,"启动后，通过悬浮齿轮配置映射。首次启用时需完成安全试运行；锁屏会释放实体触摸屏。横竖屏独立保存。");
  Shizuku.addRequestPermissionResultListener(permission);Shizuku.addBinderReceivedListenerSticky(received);Shizuku.addBinderDeadListener(dead);
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);
 }
 interface Change{void apply(int v);}
 SeekBar slider(LinearLayout root,int max,Change cb){SeekBar s=new SeekBar(this);s.setMax(max);root.addView(s);s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int v,boolean user){if(user&&!loading)cb.apply(v);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});return s;}
 TextView label(LinearLayout r,String s){TextView v=new TextView(this);v.setText(s);v.setTextSize(15);v.setTextColor(0xff334155);v.setPadding(0,cfg.dp(8),0,cfg.dp(8));r.addView(v);return v;}
 void button(LinearLayout r,String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->action.run());r.addView(b);}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 boolean ready(){try{return Shizuku.pingBinder()&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;}catch(Exception e){return false;}}
 void start(String mode,boolean back){if(!ready()){toast("请启动并授权 Shizuku");return;}if(!Settings.canDrawOverlays(this)){toast("请授予悬浮窗权限");return;}try{startForegroundService(new Intent(this,OverlayService.class).setAction(mode));if(back){moveTaskToBack(true);finish();}}catch(Exception e){toast("启动失败："+e.getMessage());}}
 void reload(){if(OverlayService.running)start("reload",false);}
 void updateLabels(){if(sizeText==null||alphaText==null)return;sizeText.setText("按键大小："+Math.round(cfg.get("size",48))+" dp");alphaText.setText("不透明度："+Math.round(cfg.get("alpha",65))+"%");}
 void refresh(){if(status==null)return;status.setText("Shizuku："+(ready()?"已授权":"未就绪")+"　悬浮窗："+(Settings.canDrawOverlays(this)?"已授权":"未授权"));orient.setText((cfg.prefix().equals("land_")?"当前：横屏":"当前：竖屏")+" · "+(cfg.configured()?"目标已设置":"目标未设置"));loading=true;size.setProgress(Math.round(cfg.get("size",48))-24);alpha.setProgress(Math.round(cfg.get("alpha",65))-10);loading=false;updateLabels();}
 @Override protected void onResume(){super.onResume();refresh();}
 @Override protected void onDestroy(){Shizuku.removeRequestPermissionResultListener(permission);Shizuku.removeBinderReceivedListener(received);Shizuku.removeBinderDeadListener(dead);super.onDestroy();}
}
