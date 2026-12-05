package io.moliyunagi.touchmap;
import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import java.io.File;
import android.os.*;
import android.view.*;
import android.widget.*;
import rikka.shizuku.Shizuku;

public final class OverlayService extends Service {
 static volatile boolean running;
 WindowManager wm;Config cfg;View overlay,gear;DisplayManager displays;String lastScreen="";
 final Runnable rotate=()->{String sig=screenSignature();if(!sig.equals(lastScreen))onRotation();};
 final DisplayManager.DisplayListener displayListener=new DisplayManager.DisplayListener(){public void onDisplayAdded(int id){}public void onDisplayRemoved(int id){}public void onDisplayChanged(int id){if(id==Display.DEFAULT_DISPLAY){main.removeCallbacks(rotate);main.postDelayed(rotate,100);}}};String mode="show";boolean bound;volatile ITouch remote;HandlerThread worker;Handler tasks;
 final Handler main=new Handler(Looper.getMainLooper());
 Shizuku.UserServiceArgs args;
 boolean wanted=false,prepared=false,engineActive=false,preparing=false,trialActive=false;
 int generation=0,virtualId=-1;String engineStatus="未启用";
 final BroadcastReceiver screenReceiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())){wanted=false;stopBackend();mode="show";render();}}};
 final Runnable heartbeat=new Runnable(){public void run(){if(!running||!prepared)return;
 if(virtualId>=0){InputDevice d=InputDevice.getDevice(virtualId);if(d==null||!"TouchMap virtual touch".equals(d.getName())){backendFailed("虚拟触摸屏已断开");return;}}
 PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);if(pm!=null&&!pm.isInteractive()){wanted=false;stopBackend();mode="show";render();return;}
 final int token=generation;ITouch r=remote;if(r==null){backendFailed("Shizuku 连接断开");return;}tasks.post(()->{String result=call(r,"H");main.post(()->{if(token!=generation||!prepared)return;if(!"OK".equals(result)){backendFailed(result);return;}main.postDelayed(this,900);});});}};

 final Shizuku.OnBinderDeadListener dead=()->main.post(()->{remote=null;bound=false;toast("Shizuku 已断开，请重新启动");stopSelf();});
 final ServiceConnection conn=new ServiceConnection(){public void onServiceConnected(ComponentName n,IBinder b){remote=ITouch.Stub.asInterface(b);main.post(()->{if(running&&wanted&&"show".equals(mode))beginBackend();});}public void onServiceDisconnected(ComponentName n){remote=null;main.post(()->{if(running)backendFailed("Shizuku 转发服务断开");});}};
 @Override public void onCreate(){super.onCreate();running=true;cfg=new Config(this);wm=(WindowManager)getSystemService(WINDOW_SERVICE);worker=new HandlerThread("TouchMap-input",android.os.Process.THREAD_PRIORITY_DISPLAY);worker.start();tasks=new Handler(worker.getLooper());
  NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("mapping","触控映射",NotificationManager.IMPORTANCE_LOW));
  PendingIntent open=PendingIntent.getService(this,1,new Intent(this,OverlayService.class).setAction("settings"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,OverlayService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  Notification n=new Notification.Builder(this,"mapping").setSmallIcon(io.moliyunagi.touchmap.R.drawable.ic_map).setContentTitle("触控映射运行中").setContentText("点击打开设置").setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"停止",stop).build()).build();startForeground(1,n);
  args=new Shizuku.UserServiceArgs(new ComponentName(this,Injector.class)).processNameSuffix("injector").daemon(false).version(4);
  displays=(DisplayManager)getSystemService(DISPLAY_SERVICE);displays.registerDisplayListener(displayListener,main);
  if(Build.VERSION.SDK_INT>=33)registerReceiver(screenReceiver,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);else registerReceiver(screenReceiver,new IntentFilter(Intent.ACTION_SCREEN_OFF));
  Shizuku.addBinderDeadListener(dead);
  try{Shizuku.bindUserService(args,conn);bound=true;}catch(Throwable e){toast("触控服务启动失败");stopSelf();}
 }
 @Override public int onStartCommand(Intent i,int flags,int id){String a=i==null?"show":i.getAction();if("stop".equals(a)){stopSelf();return START_NOT_STICKY;}if(!android.provider.Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY;}
  if("reload".equals(a)){render();if(engineActive&&"show".equals(mode))updateBackend();return START_STICKY;}
  if("show".equals(a)&&i!=null){wanted=true;mode="show";render();beginBackend();}
  else if("target".equals(a)||"key".equals(a)||"settings".equals(a)){openMode(a);}
  else{mode="show";render();}
  return START_STICKY;}
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);main.removeCallbacks(rotate);main.postDelayed(rotate,100);}
 WindowManager.LayoutParams params(int w,int h,boolean editor){WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_SPLIT_TOUCH|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,PixelFormat.TRANSLUCENT);p.gravity=Gravity.TOP|Gravity.LEFT;if(Build.VERSION.SDK_INT>=28)p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;if(Build.VERSION.SDK_INT>=30)p.setFitInsetsTypes(0);return p;}
 String screenSignature(){Point s=cfg.screen();return s.x+":"+s.y+":"+wm.getDefaultDisplay().getRotation();}
 void remove(){if(overlay!=null){try{wm.removeViewImmediate(overlay);}catch(Exception ignored){}overlay=null;}if(gear!=null){try{wm.removeViewImmediate(gear);}catch(Exception ignored){}gear=null;}}
 void render(){remove();lastScreen=screenSignature();try{if("target".equals(mode)||"key".equals(mode))editor("target".equals(mode));else if("settings".equals(mode))settings();else if("trial".equals(mode))trialPanel();else{show();showGear();}}catch(Exception e){android.util.Log.e("TouchMap","Overlay",e);toast("悬浮窗创建失败");stopSelf();}}
 void show(){if(!cfg.configured()||!engineActive)return;
  Point s=cfg.screen();int d=cfg.dp(cfg.get("size",48));float x=cfg.get("keyx",.8f)*s.x,y=cfg.get("keyy",.22f)*s.y;
  float tx=cfg.get("targetx",.5f)*s.x,ty=cfg.get("targety",.8f)*s.y;
  WindowManager.LayoutParams p=params(d,d,false);p.x=Math.max(0,Math.min(s.x-d,Math.round(x-d/2f)));p.y=Math.max(0,Math.min(s.y-d,Math.round(y-d/2f)));
  TextView b=new TextView(this);b.setText("●");b.setTextColor(Color.WHITE);b.setTextSize(18);b.setGravity(Gravity.CENTER);b.setContentDescription("映射按键");
  GradientDrawable bg=new GradientDrawable();bg.setShape(GradientDrawable.OVAL);bg.setColor(0xff1768c4);bg.setStroke(cfg.dp(1),0xffb4d7ff);b.setBackground(bg);b.setAlpha(cfg.get("alpha",65)/100f);
  if(tx>=p.x&&tx<p.x+d&&ty>=p.y&&ty<p.y+d){return;}
  p.flags|=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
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
  FrameLayout.LayoutParams bar=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);bar.bottomMargin=cfg.dp(32);bar.leftMargin=cfg.dp(20);bar.rightMargin=cfg.dp(20);frame.addView(controls,bar);
  marker.setOnTouchListener((v,e)->{int action=e.getActionMasked();if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){xy[0]=Math.max(0,Math.min(s.x-1,e.getRawX()));xy[1]=Math.max(0,Math.min(s.y-1,e.getRawY()));update.run();}return true;});
  move.setOnClickListener(v->{bar.gravity=bar.gravity==Gravity.BOTTOM?Gravity.TOP:Gravity.BOTTOM;bar.topMargin=cfg.dp(40);bar.bottomMargin=cfg.dp(36);controls.setLayoutParams(bar);});
  save.setOnClickListener(v->{cfg.point(target,xy[0]/s.x,xy[1]/s.y);mode="settings";render();toast("位置已保存");});
  cancel.setOnClickListener(v->{mode="settings";render();});
  overlay=frame;wm.addView(frame,params(-1,-1,true));
 }
 GradientDrawable rounded(int color,int dp){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(cfg.dp(dp));return g;}
 int clamp(int x,int lo,int hi){return Math.max(lo,Math.min(Math.max(lo,hi),x));}
 Rect keyRect(Point s){int d=cfg.dp(cfg.get("size",48));int x=clamp(Math.round(cfg.get("keyx",.8f)*s.x-d/2f),0,s.x-d),y=clamp(Math.round(cfg.get("keyy",.22f)*s.y-d/2f),0,s.y-d);return new Rect(x,y,x+d,y+d);}
 boolean blockedGear(int x,int y,int d,Point s){Rect r=new Rect(x,y,x+d,y+d);if(cfg.configured()){if(Rect.intersects(r,keyRect(s)))return true;int tx=Math.round(cfg.get("targetx",.5f)*s.x),ty=Math.round(cfg.get("targety",.8f)*s.y);if(r.contains(tx,ty))return true;}return false;}
 void showGear(){
  Point s=cfg.screen();int d=cfg.dp(36),m=cfg.dp(12),top=cfg.dp(42),bottom=cfg.dp(36);
  WindowManager.LayoutParams p=params(d,d,false);
  p.x=clamp(Math.round(cfg.get("gearx",.06f)*s.x-d/2f),m,s.x-d-m);
  p.y=clamp(Math.round(cfg.get("geary",.16f)*s.y-d/2f),top,s.y-d-bottom);
  if(blockedGear(p.x,p.y,d,s)){int[][] candidates={{m,top},{s.x-d-m,top},{m,s.y-d-bottom},{s.x-d-m,s.y-d-bottom},{m,s.y/2-d/2},{s.x-d-m,s.y/2-d/2}};for(int[] a:candidates){if(!blockedGear(a[0],a[1],d,s)){p.x=a[0];p.y=a[1];break;}}}
  TextView g=new TextView(this);g.setText("⚙");g.setTextSize(23);g.setTextColor(Color.WHITE);g.setGravity(Gravity.CENTER);g.setContentDescription("打开悬浮设置");g.setBackground(rounded(0xcc273746,18));gear=g;
  g.setOnTouchListener(new View.OnTouchListener(){float sx,sy;int ox,oy;boolean moved;public boolean onTouch(View v,MotionEvent e){switch(e.getActionMasked()){
   case MotionEvent.ACTION_DOWN:sx=e.getRawX();sy=e.getRawY();ox=p.x;oy=p.y;moved=false;return true;
   case MotionEvent.ACTION_MOVE:float dx=e.getRawX()-sx,dy=e.getRawY()-sy;if(Math.hypot(dx,dy)>ViewConfiguration.get(OverlayService.this).getScaledTouchSlop())moved=true;if(moved){int nx=clamp(ox+Math.round(dx),m,s.x-d-m),ny=clamp(oy+Math.round(dy),top,s.y-d-bottom);if(!blockedGear(nx,ny,d,s)){p.x=nx;p.y=ny;wm.updateViewLayout(g,p);}}return true;
   case MotionEvent.ACTION_UP:if(moved){cfg.set("gearx",(p.x+d/2f)/s.x);cfg.set("geary",(p.y+d/2f)/s.y);}else{openMode("settings");}return true;
   default:return true;
  }}});wm.addView(g,p);
 }
 Button panelButton(LinearLayout parent,String label,Runnable onClick){Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(14);b.setMinHeight(cfg.dp(42));b.setMinimumHeight(cfg.dp(42));b.setOnClickListener(v->onClick.run());parent.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
 TextView panelText(LinearLayout parent,String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(14);t.setTextColor(0xfff1f5f9);parent.addView(t);return t;}
 void panelSlider(LinearLayout parent,String key,String name,int min,int max,int def,String unit,TextView preview){TextView label=panelText(parent,name+"："+Math.round(cfg.get(key,def))+unit);SeekBar bar=new SeekBar(this);bar.setMax(max-min);bar.setProgress(Math.round(cfg.get(key,def))-min);parent.addView(bar,new LinearLayout.LayoutParams(-1,cfg.dp(38)));bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int value,boolean from){if(!from)return;int v=value+min;cfg.set(key,v);label.setText(name+"："+v+unit);preview.setAlpha(cfg.get("alpha",65)/100f);int d=cfg.dp(cfg.get("size",48));preview.setLayoutParams(new FrameLayout.LayoutParams(d,d,Gravity.CENTER));}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});}
 void settings(){
  Point s=cfg.screen();boolean landscape=s.x>s.y;
  ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setBackground(rounded(0xf51c2836,14));
  LinearLayout body=new LinearLayout(this);body.setOrientation(1);body.setPadding(cfg.dp(12),cfg.dp(8),cfg.dp(12),cfg.dp(8));scroll.addView(body);
  TextView title=panelText(body,(landscape?"横屏":"竖屏")+" · 悬浮设置");title.setTextSize(18);title.setGravity(Gravity.CENTER);
  panelText(body,(cfg.configured()?"目标已设置":"尚未设置目标位置")+" · "+engineStatus);
  LinearLayout columns=new LinearLayout(this);columns.setOrientation(landscape?0:1);body.addView(columns,new LinearLayout.LayoutParams(-1,-2));
  LinearLayout left=new LinearLayout(this);left.setOrientation(1);LinearLayout right=new LinearLayout(this);right.setOrientation(1);
  if(landscape){columns.addView(left,new LinearLayout.LayoutParams(0,-2,1));columns.addView(right,new LinearLayout.LayoutParams(0,-2,1));}else{columns.addView(left,new LinearLayout.LayoutParams(-1,-2));columns.addView(right,new LinearLayout.LayoutParams(-1,-2));}
  panelButton(left,"设置点击位置",()->{mode="target";render();});panelButton(left,"设置按键位置",()->{mode="key";render();});
  FrameLayout previewBox=new FrameLayout(this);left.addView(previewBox,new LinearLayout.LayoutParams(-1,cfg.dp(124)));
  TextView preview=new TextView(this);preview.setText("●");preview.setTextColor(Color.WHITE);preview.setGravity(Gravity.CENTER);GradientDrawable bg=new GradientDrawable();bg.setShape(GradientDrawable.OVAL);bg.setColor(0xff1768c4);preview.setBackground(bg);preview.setAlpha(cfg.get("alpha",65)/100f);int d=cfg.dp(cfg.get("size",48));previewBox.addView(preview,new FrameLayout.LayoutParams(d,d,Gravity.CENTER));
  panelSlider(right,"size","按键大小",24,120,48," dp",preview);panelSlider(right,"alpha","不透明度",10,100,65,"%",preview);
  panelButton(right,"启用 / 完成设置",()->{if(!cfg.configured()){toast("请先设置目标位置");return;}wanted=true;mode="show";render();if(engineActive)updateBackend();else beginBackend();});
  panelButton(right,"关闭映射",()->{wanted=false;stopBackend();mode="show";render();});
  panelButton(right,"停止悬浮映射",this::stopSelf);
  int width=Math.min(s.x-cfg.dp(32),cfg.dp(landscape?560:340));int height=Math.min(s.y-cfg.dp(56),cfg.dp(landscape?300:480));
  WindowManager.LayoutParams p=params(width,height,false);p.x=(s.x-width)/2;p.y=(s.y-height)/2;overlay=scroll;wm.addView(scroll,p);
 }
 String call(ITouch r,String command){try{return r.command(command);}catch(Throwable e){return "ERROR "+e.getMessage();}}
 int[] paramsForBackend(){
  if(!cfg.configured())return null;Point s=cfg.screen();Rect k=keyRect(s);int x=clamp(Math.round(cfg.get("targetx",.5f)*s.x),0,s.x-1),y=clamp(Math.round(cfg.get("targety",.8f)*s.y),0,s.y-1);
  if(k.contains(x,y)||k.right>s.x||k.bottom>s.y)return null;
  return new int[]{s.x,s.y,wm.getDefaultDisplay().getRotation(),k.left,k.top,k.right,k.bottom,x,y};
 }
 String configCommand(int[] values){StringBuilder b=new StringBuilder("U");for(int v:values)b.append(' ').append(v);return b.toString();}
 void openMode(String next){
  if(preparing||trialActive){wanted=false;stopBackend();}
  else if(engineActive){ITouch r=remote;int token=generation;tasks.post(()->{String s=r==null?"ERROR 服务断开":call(r,"P");main.post(()->{if(token==generation&&!"OK".equals(s))backendFailed(s);});});}
  mode=next;render();
 }
 void onRotation(){
  if(preparing||trialActive){stopBackend();mode="show";}
  if("target".equals(mode)||"key".equals(mode))mode="settings";
  if(engineActive&&"show".equals(mode)){if(paramsForBackend()==null)stopBackend();else updateBackend();}
  render();
  if(wanted&&"show".equals(mode)&&!engineActive&&cfg.configured())main.postDelayed(()->{if(running&&wanted&&"show".equals(mode))beginBackend();},300);
 }
 void beginBackend(){
  if(!running||preparing||engineActive||trialActive||!wanted||!"show".equals(mode))return;
  int[] values=paramsForBackend();if(values==null){engineStatus="未配置或位置重叠";mode="settings";render();return;}
  ITouch r=remote;if(r==null){engineStatus="等待 Shizuku";return;}
  preparing=true;engineStatus="准备虚拟触摸屏";final int token=++generation;
  String path=new File(getApplicationInfo().nativeLibraryDir,"libtouchmapd.so").getAbsolutePath();
  tasks.post(()->{String result;try{result=r.prepare(path,values);}catch(Throwable e){result="ERROR "+e.getMessage();}final String res=result;
   main.post(()->{if(token!=generation||!running)return;if(!"READY".equals(res)){backendFailed(res);return;}prepared=true;main.removeCallbacks(heartbeat);main.post(heartbeat);findVirtual(token,SystemClock.elapsedRealtime()+4000);});});
 }
 void findVirtual(int token,long until){
  if(token!=generation||!running)return;
  int found=-1;for(int id:InputDevice.getDeviceIds()){InputDevice d=InputDevice.getDevice(id);if(d!=null&&"TouchMap virtual touch".equals(d.getName())&&(d.getSources()&InputDevice.SOURCE_TOUCHSCREEN)==InputDevice.SOURCE_TOUCHSCREEN){found=id;break;}}
  if(found<0){if(SystemClock.elapsedRealtime()>=until){backendFailed("系统未识别虚拟触摸屏，未接管实体屏");return;}main.postDelayed(()->findVirtual(token,until),100);return;}
  virtualId=found;mode="trial";trialActive=true;engineStatus="安全试运行";render();
  main.postDelayed(()->{
   if(token!=generation||!trialActive)return;ITouch r=remote;if(r==null){backendFailed("Shizuku 服务断开");return;}
   tasks.post(()->{String result=call(r,"G");main.post(()->{if(token!=generation)return;if(!"ACTIVE".equals(result)){backendFailed(result);return;}preparing=false;render();});});
  },350);
 }
 void trialPanel(){
  Point s=cfg.screen();LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);layout.setPadding(cfg.dp(16),cfg.dp(12),cfg.dp(16),cfg.dp(12));layout.setBackground(rounded(0xf51c2836,14));
  TextView title=panelText(layout,"多指映射安全试运行");title.setTextSize(18);
  panelText(layout,preparing?"正在接管，请松开所有手指。":"请点击下方确认键。若触摸异常，不操作，10 秒内自动恢复原触摸屏。");
  Button confirm=panelButton(layout,"确认触控正常",()->{});confirm.setEnabled(!preparing);
  confirm.setOnTouchListener(new View.OnTouchListener(){boolean valid;public boolean onTouch(View v,MotionEvent e){int a=e.getActionMasked();if(a==MotionEvent.ACTION_DOWN){valid=e.getDeviceId()==virtualId;return true;}if(a==MotionEvent.ACTION_CANCEL){valid=false;return true;}if(a==MotionEvent.ACTION_UP){if(valid&&e.getDeviceId()==virtualId&&e.getX()>=0&&e.getX()<v.getWidth()&&e.getY()>=0&&e.getY()<v.getHeight()){confirm.setEnabled(false);confirmBackend();}return true;}return true;}});
  panelButton(layout,"取消 / 恢复原触控",()->{wanted=false;stopBackend();mode="show";render();});
  int width=Math.min(s.x-cfg.dp(24),cfg.dp(380));int height=Math.min(s.y-cfg.dp(56),cfg.dp(220));
  ScrollView scroll=new ScrollView(this);scroll.addView(layout);WindowManager.LayoutParams p=params(width,height,false);p.x=(s.x-width)/2;p.y=(s.y-height)/2;overlay=scroll;wm.addView(scroll,p);
 }
 void confirmBackend(){
  if(!trialActive||preparing)return;final int token=generation;ITouch r=remote;if(r==null){backendFailed("Shizuku 服务断开");return;}
  tasks.post(()->{String res=call(r,"C");main.post(()->{if(token!=generation||!running)return;if(!"OK".equals(res)){backendFailed(res);return;}trialActive=false;engineActive=true;engineStatus="多指映射运行中";mode="show";render();});});
 }
 void updateBackend(){
  if(!engineActive)return;int[] values=paramsForBackend();if(values==null){stopBackend();render();return;}ITouch r=remote;int token=generation;
  tasks.post(()->{String res=r==null?"ERROR Shizuku 服务断开":call(r,configCommand(values));main.post(()->{if(token==generation&&!"OK".equals(res))backendFailed(res);});});
 }
 void stopBackend(){
  ++generation;main.removeCallbacks(heartbeat);prepared=false;preparing=false;trialActive=false;engineActive=false;virtualId=-1;engineStatus="未启用";ITouch r=remote;
  if(r!=null&&tasks!=null)tasks.post(()->call(r,"S"));
 }
 void backendFailed(String message){
  if(!running)return;wanted=false;stopBackend();engineStatus=message.replaceFirst("^ERROR ","");mode="settings";render();toast(engineStatus);
 }
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 @Override public void onDestroy(){running=false;wanted=false;stopBackend();try{unregisterReceiver(screenReceiver);}catch(Exception ignored){}main.removeCallbacks(rotate);if(displays!=null)displays.unregisterDisplayListener(displayListener);remove();Shizuku.removeBinderDeadListener(dead);if(bound&&tasks!=null)tasks.post(()->{try{Shizuku.unbindUserService(args,conn,true);}catch(Throwable ignored){}});remote=null;if(worker!=null)worker.quitSafely();super.onDestroy();}
}
