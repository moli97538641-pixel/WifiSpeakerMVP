package io.moliyunagi.touchmap;
import android.os.SystemClock;
import android.view.InputEvent;
import android.view.InputDevice;
import android.view.MotionEvent;
import java.lang.reflect.Method;

public final class Injector extends ITouch.Stub {
 private Object manager;
 private Method inject;
 public Injector() {}
 private void init() throws Exception {
  if (inject != null) return;
  Exception last=null;
  for(String n:new String[]{"android.hardware.input.InputManagerGlobal","android.hardware.input.InputManager"}) {
   try {
    Class<?> c=Class.forName(n);
    Method get=c.getDeclaredMethod("getInstance");get.setAccessible(true);
    Object m=get.invoke(null);
    Method f=c.getMethod("injectInputEvent",InputEvent.class,int.class);f.setAccessible(true);
    manager=m;inject=f;return;
   } catch(Exception e){last=e;}
  }
  throw last;
 }
 @Override public synchronized boolean tap(float x,float y) {
  if (!Float.isFinite(x)||!Float.isFinite(y)||x<0||y<0) return false;
  MotionEvent down=null,up=null;
  try {
   init();
   long t=SystemClock.uptimeMillis();
   down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,x,y,0);
   up=MotionEvent.obtain(t,t,MotionEvent.ACTION_UP,x,y,0);
   down.setSource(InputDevice.SOURCE_TOUCHSCREEN);up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
   boolean a=Boolean.TRUE.equals(inject.invoke(manager,down,0));
   boolean b=Boolean.TRUE.equals(inject.invoke(manager,up,0));
   return a&&b;
  }catch(Throwable e){android.util.Log.e("TouchMap","Injection failed",e);return false;}
  finally{if(down!=null)down.recycle();if(up!=null)up.recycle();}
 }
 private long gestureStart;
 @Override public synchronized boolean gesture(int action,float x,float y,int pointerId){
  if(!Float.isFinite(x)||!Float.isFinite(y)||x<0||y<0||pointerId<0||pointerId>31)return false;
  MotionEvent ev=null;
  try{
   init();long now=SystemClock.uptimeMillis();if(action==MotionEvent.ACTION_DOWN)gestureStart=now;else if(gestureStart==0)return false;
   MotionEvent.PointerProperties prop=new MotionEvent.PointerProperties();prop.id=pointerId;prop.toolType=MotionEvent.TOOL_TYPE_FINGER;
   MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();coords.x=x;coords.y=y;coords.pressure=action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL?0:1;coords.size=.1f;
   ev=MotionEvent.obtain(gestureStart,now,action,1,new MotionEvent.PointerProperties[]{prop},new MotionEvent.PointerCoords[]{coords},0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
   boolean ok=Boolean.TRUE.equals(inject.invoke(manager,ev,0));if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||!ok)gestureStart=0;return ok;
  }catch(Throwable e){gestureStart=0;return false;}finally{if(ev!=null)ev.recycle();}
 }
 @Override public String report(){
  StringBuilder out=new StringBuilder();
  out.append("Shell UID: ").append(android.os.Process.myUid()).append("\n");
  try{
   java.lang.Process p=new ProcessBuilder("sh","-c","aflags list 2>/dev/null | grep -F enable_multi_device_same_window_stream").redirectErrorStream(true).start();
   if(p.waitFor(4,java.util.concurrent.TimeUnit.SECONDS)){
    java.io.BufferedReader r=new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()));String line;boolean found=false;
    while((line=r.readLine())!=null){out.append(line).append("\n");found=true;}
    if(!found)out.append("多设备并行开关：未查询到\n");
   }else{p.destroyForcibly();out.append("开关查询超时\n");}
  }catch(Throwable e){out.append("开关查询不可用\n");}
  try{out.append("/dev/uinput: ").append(android.system.Os.access("/dev/uinput",android.system.OsConstants.W_OK)?"可写":"不可写").append("\n");}catch(Throwable e){out.append("/dev/uinput: 不可访问\n");}
  try{java.io.File[] nodes=new java.io.File("/dev/input").listFiles();int readable=0,writable=0,total=0;if(nodes!=null)for(java.io.File node:nodes){if(!node.getName().startsWith("event"))continue;total++;try{if(android.system.Os.access(node.getPath(),android.system.OsConstants.R_OK))readable++;}catch(Throwable ignored){}try{if(android.system.Os.access(node.getPath(),android.system.OsConstants.W_OK))writable++;}catch(Throwable ignored){}}
   out.append("事件节点：").append(total).append(" 个，读 ").append(readable).append("，写 ").append(writable).append("\n");
  }catch(Throwable e){out.append("事件节点：不可查询\n");}
  return out.toString();
 }
 @Override public void destroy(){System.exit(0);}
}
