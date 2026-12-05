package io.moliyunagi.touchmap;
import android.app.*;
import android.os.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import rikka.shizuku.Shizuku;
public final class MainActivity extends Activity {
 private final ExecutorService work=Executors.newSingleThreadExecutor();
 private volatile ITouch remote; private boolean bound=false,active=false,testing=false;
 private Shizuku.UserServiceArgs args; private TextView report; private Pad pad;
 private WindowManager wm; private View key; private float targetX,targetY,originX,originY,lastX,lastY;
 private int testId=0; private boolean gestureActive=false;
 private final Shizuku.OnRequestPermissionResultListener permission=(code,result)->runOnUiThread(()->{if(result==PackageManager.PERMISSION_GRANTED)connect();else report.setText("Shizuku 未授权");});
 private final ServiceConnection conn=new ServiceConnection(){public void onServiceConnected(ComponentName n,IBinder b){remote=ITouch.Stub.asInterface(b);bound=true;refreshReport();}public void onServiceDisconnected(ComponentName n){remote=null;runOnUiThread(()->report.setText("Shizuku 服务断开"));}};
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SPLIT_TOUCH|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  wm=(WindowManager)getSystemService(WINDOW_SERVICE);
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(8),dp(8),dp(8),dp(8));setContentView(root);
  TextView header=new TextView(this);header.setText("多指触控兼容性检测 · 不修改系统");header.setTextSize(18);root.addView(header);
  LinearLayout buttons=new LinearLayout(this);root.addView(buttons);
  addButton(buttons,"授权 / 查询",()->connect());addButton(buttons,"开始测试",()->startTest());addButton(buttons,"停止",()->stopTest());
  report=new TextView(this);report.setTextSize(12);report.setText("请启动 Shizuku 后授权。");report.setMaxLines(5);root.addView(report);
  pad=new Pad();root.addView(pad,new LinearLayout.LayoutParams(-1,0,1));
  Shizuku.addRequestPermissionResultListener(permission);
  args=new Shizuku.UserServiceArgs(new ComponentName(this,Injector.class)).processNameSuffix("probe").daemon(false).version(3);
  if(Shizuku.pingBinder()&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED)connect();
 }
 void addButton(LinearLayout row,String title,Runnable call){Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setOnClickListener(v->call.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));}
 void connect(){try{if(!Shizuku.pingBinder()){report.setText("请先启动 Shizuku");return;}if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED){Shizuku.requestPermission(1);return;}if(remote!=null){refreshReport();return;}if(!bound){Shizuku.bindUserService(args,conn);bound=true;}report.setText("正在连接 Shizuku");}catch(Throwable e){report.setText("连接失败："+e.getMessage());}}
 void refreshReport(){ITouch r=remote;if(r==null)return;work.execute(()->{try{String s=r.report();runOnUiThread(()->report.setText(s));}catch(Throwable e){runOnUiThread(()->report.setText("查询失败："+e.getMessage()));}});}
 void startTest(){if(remote==null){connect();return;}if(!Settings.canDrawOverlays(this)){startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));return;}
  stopTest();testing=true;pad.reset();pad.post(this::showKey);}
 void showKey(){if(!active||!testing||key!=null||pad.getWidth()==0)return;
  int[] loc=new int[2];pad.getLocationOnScreen(loc);targetX=loc[0]+pad.getWidth()*.76f;targetY=loc[1]+pad.getHeight()*.72f;
  int d=dp(58);WindowManager.LayoutParams p=new WindowManager.LayoutParams(d,d,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SPLIT_TOUCH|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
  p.gravity=Gravity.TOP|Gravity.LEFT;if(Build.VERSION.SDK_INT>=30)p.setFitInsetsTypes(0);
  p.x=loc[0]+(int)(pad.getWidth()*.76f)-d/2;p.y=loc[1]+dp(45);
  TextView b=new TextView(this);b.setGravity(Gravity.CENTER);b.setText("映射\n测试");b.setTextColor(Color.WHITE);b.setTextSize(13);GradientDrawable bg=new GradientDrawable();bg.setColor(0xff1565c0);bg.setShape(GradientDrawable.OVAL);b.setBackground(bg);key=b;
  b.setOnTouchListener((v,e)->{if(!active||!testing)return true;int a=e.getActionMasked();if(a==MotionEvent.ACTION_DOWN){originX=e.getRawX();originY=e.getRawY();lastX=targetX;lastY=targetY;gestureActive=true;pad.presses++;send(a,lastX,lastY);pad.invalidate();}
   else if(gestureActive&&(a==MotionEvent.ACTION_MOVE||a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL)){lastX=Math.max(loc[0],Math.min(loc[0]+pad.getWidth()-1,targetX+e.getRawX()-originX));lastY=Math.max(loc[1],Math.min(loc[1]+pad.getHeight()-1,targetY+e.getRawY()-originY));send(a,lastX,lastY);if(a!=MotionEvent.ACTION_MOVE)gestureActive=false;}return true;});
  try{wm.addView(b,p);}catch(Exception e){key=null;testing=false;report.setText("悬浮窗创建失败："+e.getMessage());}
 }
 void send(int a,float x,float y){ITouch r=remote;int id=testId;if(r==null)return;work.execute(()->{try{if(!r.gesture(a,x,y,id))runOnUiThread(()->{pad.errors++;pad.invalidate();});}catch(Throwable e){runOnUiThread(()->{pad.errors++;pad.invalidate();});}});}
 void stopTest(){testing=false;if(gestureActive){send(MotionEvent.ACTION_CANCEL,lastX,lastY);gestureActive=false;}if(key!=null){try{wm.removeViewImmediate(key);}catch(Throwable ignored){}key=null;}}
 @Override protected void onResume(){super.onResume();active=true;}
 @Override protected void onPause(){stopTest();active=false;super.onPause();}
 @Override protected void onDestroy(){stopTest();Shizuku.removeRequestPermissionResultListener(permission);if(bound)try{Shizuku.unbindUserService(args,conn,true);}catch(Throwable ignored){}remote=null;work.shutdown();super.onDestroy();}
 final class Pad extends View {
  final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);int physicalId=Integer.MIN_VALUE,physicalCancels,physicalMoves,injectedDowns,injectedMoves,presses,errors;boolean physicalHeld;float fx,fy,ix,iy;String last="";
  Pad(){super(MainActivity.this);setBackgroundColor(0xff101923);}
  void reset(){physicalId=Integer.MIN_VALUE;physicalCancels=physicalMoves=injectedDowns=injectedMoves=presses=errors=0;physicalHeld=false;last="";invalidate();}
  @Override public boolean onTouchEvent(MotionEvent e){int a=e.getActionMasked(),device=e.getDeviceId();if(physicalId==Integer.MIN_VALUE&&a==MotionEvent.ACTION_DOWN&&e.getX()<getWidth()*.48f)physicalId=device;
   if(device==physicalId){if(a==MotionEvent.ACTION_DOWN){physicalHeld=true;fx=e.getX();fy=e.getY();}else if(a==MotionEvent.ACTION_MOVE){physicalMoves++;fx=e.getX();fy=e.getY();}else if(a==MotionEvent.ACTION_CANCEL){physicalCancels++;physicalHeld=false;}else if(a==MotionEvent.ACTION_UP)physicalHeld=false;}
   else{if(a==MotionEvent.ACTION_DOWN)injectedDowns++;if(a==MotionEvent.ACTION_MOVE)injectedMoves++;ix=e.getX();iy=e.getY();}
   last="设备 "+device+" · "+MotionEvent.actionToString(e.getAction());invalidate();return true;
  }
  void text(Canvas c,String s,float x,float y,int color,int size){paint.setColor(color);paint.setStyle(Paint.Style.FILL);paint.setTextSize(dp(size));c.drawText(s,x,y,paint);}
  @Override protected void onDraw(Canvas c){super.onDraw(c);float w=getWidth(),h=getHeight();paint.setColor(0xff396a55);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));c.drawRect(dp(5),dp(5),w*.48f,h-dp(5),paint);paint.setColor(0xff4385c8);c.drawRect(w*.52f,dp(5),w-dp(5),h-dp(5),paint);
   text(c,"左手：持续拖动",dp(12),dp(24),Color.WHITE,14);text(c,"右手：按住蓝键并拖动",w*.52f+dp(6),dp(24),Color.WHITE,13);
   int[] loc=new int[2];getLocationOnScreen(loc);paint.setStyle(Paint.Style.STROKE);paint.setColor(0xff70c9ff);c.drawCircle(w*.76f,h*.72f,dp(18),paint);paint.setStyle(Paint.Style.FILL);
   if(physicalId!=Integer.MIN_VALUE){paint.setColor(physicalHeld?0xff55d99a:0xffed7777);c.drawCircle(fx,fy,dp(12),paint);}if(injectedDowns>0){paint.setColor(0xff60a5fa);c.drawCircle(ix,iy,dp(9),paint);}
   text(c,"原始触摸取消："+physicalCancels,dp(12),dp(46),physicalCancels>0?0xffff8383:0xff91e0ae,14);
   text(c,"原始移动："+physicalMoves,dp(12),dp(66),Color.WHITE,12);
   text(c,"虚拟按下："+presses+" / 到达："+injectedDowns,w*.52f+dp(6),dp(106),Color.WHITE,12);
   text(c,"映射移动："+injectedMoves+" / 错误："+errors,w*.52f+dp(6),dp(126),Color.WHITE,12);
   text(c,last,dp(12),h-dp(16),0xffcbd5e1,11);
  }
 }
}
