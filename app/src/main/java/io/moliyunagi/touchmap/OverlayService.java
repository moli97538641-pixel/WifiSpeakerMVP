package io.moliyunagi.touchmap;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import rikka.shizuku.Shizuku;

public final class OverlayService extends Service {
 static volatile boolean running;
 WindowManager wm;Config cfg;View overlay;String mode="show";boolean bound;volatile ITouch remote;HandlerThread worker;Handler tasks;
 final Handler main=new Handler(Looper.getMainLooper());
 Shizuku.UserServiceArgs args;
 final Shizuku.OnBinderDeadListener dead=()->main.post(()->{remote=null;bound=false;toast("Shizuku 已断开，请重新启动");stopSelf();});
 final ServiceConnection conn=new ServiceConnection(){public void onServiceConnected(ComponentName n,IBinder b){remote=ITouch.Stub.asInterface(b);}public void onServiceDisconnected(ComponentName n){remote=null;}};
 @Override public void onCreate(){super.onCreate();running=true;cfg=new Config(this);wm=(WindowManager)getSystemService(WINDOW_SERVICE);worker=new HandlerThread("TouchMap-input",android.os.Process.THREAD_PRIORITY_DISPLAY);worker.start();tasks=new Handler(worker.getLooper());
  NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("mapping","触控映射",NotificationManager.IMPORTANCE_LOW));
  PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,OverlayService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  Notification n=new Notification.Builder(this,"mapping").setSmallIcon(io.moliyunagi.touchmap.R.drawable.ic_map).setContentTitle("触控映射运行中").setContentText("点击打开设置").setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"停止",stop).build()).build();startForeground(1,n);
  args=new Shizuku.UserServiceArgs(new ComponentName(this,Injector.class)).processNameSuffix("injector").daemon(false).version(1);
  Shizuku.addBinderDeadListener(dead);
  try{Shizuku.bindUserService(args,conn);bound=true;}catch(Throwable e){toast("触控服务启动失败");stopSelf();}
 }
 @Override public int onStartCommand(Intent i,int flags,int id){String a=i==null?"show":i.getAction();if("stop".equals(a)){stopSelf();return START_NOT_STICKY;}if(a!=null&&!"reload".equals(a))mode=a;if(!android.provider.Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY;}render();return START_STICKY;}
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(!"show".equals(mode)){mode="show";toast("屏幕方向已改变，请重新设置");}main.post(this::render);}
 WindowManager.LayoutParams params(int w,int h,boolean editor){WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,PixelFormat.TRANSLUCENT);p.gravity=Gravity.TOP|Gravity.LEFT;if(Build.VERSION.SDK_INT>=28)p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;if(Build.VERSION.SDK_INT>=30)p.setFitInsetsTypes(0);return p;}
 void remove(){if(overlay!=null){try{wm.removeViewImmediate(overlay);}catch(Exception ignored){}overlay=null;}}
 void render(){remove();try{if("target".equals(mode)||"key".equals(mode))editor("target".equals(mode));else show();}catch(Exception e){toast("悬浮窗创建失败");stopSelf();}}
 void show(){if(!cfg.configured())return;
  Point s=cfg.screen();int d=cfg.dp(cfg.get("size",48));float x=cfg.get("keyx",.8f)*s.x,y=cfg.get("keyy",.22f)*s.y;
  float tx=cfg.get("targetx",.5f)*s.x,ty=cfg.get("targety",.8f)*s.y;
  WindowManager.LayoutParams p=params(d,d,false);p.x=Math.max(0,Math.min(s.x-d,Math.round(x-d/2f)));p.y=Math.max(0,Math.min(s.y-d,Math.round(y-d/2f)));
  TextView b=new TextView(this);b.setText("●");b.setTextColor(Color.WHITE);b.setTextSize(18);b.setGravity(Gravity.CENTER);b.setContentDescription("映射按键");
  GradientDrawable bg=new GradientDrawable();bg.setShape(GradientDrawable.OVAL);bg.setColor(0xff1768c4);bg.setStroke(cfg.dp(1),0xffb4d7ff);b.setBackground(bg);b.setAlpha(cfg.get("alpha",65)/100f);
  if(tx>=p.x&&tx<p.x+d&&ty>=p.y&&ty<p.y+d){toast("目标与悬浮键重叠，请重新定位");return;}
  b.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN){v.setPressed(true);ITouch r=remote;if(r==null){toast("触控服务未就绪，请稍后再按");return true;}tasks.post(()->{try{if(!r.tap(tx,ty))main.post(()->toast("触摸注入失败"));}catch(Exception ex){main.post(()->toast("Shizuku 连接已断开"));}});}else if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){v.setPressed(false);}return true;});
  overlay=b;wm.addView(b,p);
 }
 void editor(boolean target){Point s=cfg.screen();FrameLayout frame=new FrameLayout(this);frame.setBackgroundColor(0x22000000);
  float[] xy={cfg.get(target?"targetx":"keyx",target?.5f:.8f)*s.x,cfg.get(target?"targety":"keyy",target?.8f:.22f)*s.y};
  View marker=new View(this){final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);@Override protected void onDraw(Canvas c){int[] loc=new int[2];getLocationOnScreen(loc);float x=xy[0]-loc[0],y=xy[1]-loc[1];p.setColor(target?0xffffce53:0xff5eb4ff);p.setStrokeWidth(cfg.dp(2));p.setStyle(Paint.Style.STROKE);float r=target?cfg.dp(16):cfg.dp(cfg.get("size",48))/2f;c.drawCircle(x,y,r,p);if(target){c.drawLine(x-r*1.5f,y,x+r*1.5f,y,p);c.drawLine(x,y-r*1.5f,x,y+r*1.5f,p);}}};
  frame.addView(marker,new FrameLayout.LayoutParams(-1,-1));
  LinearLayout controls=new LinearLayout(this);controls.setOrientation(1);controls.setPadding(cfg.dp(12),cfg.dp(6),cfg.dp(12),cfg.dp(6));controls.setBackgroundColor(0xee172331);
  TextView tip=new TextView(this);tip.setTextColor(Color.WHITE);tip.setTextSize(14);controls.addView(tip);
  Runnable update=()->{tip.setText((target?"点按或拖动十字，设置被点击位置":"点按或拖动圆圈，设置悬浮键位置")+"  "+Math.round(xy[0])+", "+Math.round(xy[1]));marker.invalidate();};update.run();
  LinearLayout buttons=new LinearLayout(this);Button save=new Button(this),cancel=new Button(this),move=new Button(this);save.setText("保存");cancel.setText("取消");move.setText("移动工具栏");buttons.addView(save,new LinearLayout.LayoutParams(0,-2,1));buttons.addView(cancel,new LinearLayout.LayoutParams(0,-2,1));buttons.addView(move,new LinearLayout.LayoutParams(0,-2,1));controls.addView(buttons);
  FrameLayout.LayoutParams bar=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);bar.bottomMargin=cfg.dp(36);frame.addView(controls,bar);
  marker.setOnTouchListener((v,e)->{int action=e.getActionMasked();if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){xy[0]=Math.max(0,Math.min(s.x-1,e.getRawX()));xy[1]=Math.max(0,Math.min(s.y-1,e.getRawY()));update.run();}return true;});
  move.setOnClickListener(v->{bar.gravity=bar.gravity==Gravity.BOTTOM?Gravity.TOP:Gravity.BOTTOM;bar.topMargin=cfg.dp(40);bar.bottomMargin=cfg.dp(36);controls.setLayoutParams(bar);});
  save.setOnClickListener(v->{cfg.point(target,xy[0]/s.x,xy[1]/s.y);mode="show";render();toast("位置已保存");});
  cancel.setOnClickListener(v->{mode="show";render();});
  overlay=frame;wm.addView(frame,params(-1,-1,true));
 }
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 @Override public void onDestroy(){running=false;remove();Shizuku.removeBinderDeadListener(dead);if(bound)try{Shizuku.unbindUserService(args,conn,true);}catch(Throwable ignored){}remote=null;if(worker!=null)worker.quitSafely();super.onDestroy();}
}
