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
 @Override public void destroy(){System.exit(0);}
}
