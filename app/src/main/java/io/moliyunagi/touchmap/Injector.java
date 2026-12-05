package io.moliyunagi.touchmap;
import android.os.SystemClock;
import android.os.IBinder;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.concurrent.TimeUnit;
public final class Injector extends ITouch.Stub {
 private Process child;
 private BufferedWriter input;
 private BufferedReader output;
 private IBinder owner;
 private IBinder.DeathRecipient ownerDeath;
 public Injector(){}
 private String read(long timeout) throws Exception {
  long end=SystemClock.elapsedRealtime()+timeout;
  while(SystemClock.elapsedRealtime()<end){
   if(output.ready()){String s=output.readLine();return s==null?"ERROR 转发进程退出":s;}
   if(child==null||!child.isAlive())return "ERROR 转发进程退出";
   SystemClock.sleep(15);
  }
  return "ERROR 转发进程响应超时";
 }
 private void send(String s)throws IOException {input.write(s);input.newLine();input.flush();}
 private void stop(){IBinder oldOwner=owner;IBinder.DeathRecipient oldDeath=ownerDeath;owner=null;ownerDeath=null;if(oldOwner!=null&&oldDeath!=null)try{oldOwner.unlinkToDeath(oldDeath,0);}catch(Throwable ignored){}Process p=child;try{if(p!=null&&p.isAlive()){send("S");if(!p.waitFor(400,TimeUnit.MILLISECONDS)){p.destroy();if(!p.waitFor(400,TimeUnit.MILLISECONDS))p.destroyForcibly();}}}catch(Throwable e){if(p!=null)p.destroyForcibly();}finally{try{if(input!=null)input.close();}catch(Exception ignored){}try{if(output!=null)output.close();}catch(Exception ignored){}child=null;input=null;output=null;}}
 @Override public synchronized String prepare(String path,int[] params,IBinder client){
  stop();
  File temp=null;
  try{
   if(path==null||!path.startsWith("/data/app/")||!path.endsWith("/libtouchmapd.so")||params==null||params.length!=9)return "ERROR 安装路径或参数无效";
   if(client==null||!client.isBinderAlive())return "ERROR 控制进程未就绪";
   owner=client;ownerDeath=()->{synchronized(Injector.this){if(owner==client)stop();}};
   client.linkToDeath(ownerDeath,0);
   temp=File.createTempFile("touchmap-", ".bin",new File("/data/local/tmp"));
   Files.copy(new File(path).toPath(),temp.toPath(),StandardCopyOption.REPLACE_EXISTING);
   if(!temp.setExecutable(true,true))throw new IOException("不能设置执行权限");
   ArrayList<String> args=new ArrayList<>();args.add(temp.getAbsolutePath());for(int v:params)args.add(Integer.toString(v));
   child=new ProcessBuilder(args).redirectErrorStream(true).start();
   input=new BufferedWriter(new OutputStreamWriter(child.getOutputStream(),"UTF-8"));
   output=new BufferedReader(new InputStreamReader(child.getInputStream(),"UTF-8"));
   String r=read(8000);if(!"READY".equals(r))stop();return r;
  }catch(Throwable e){stop();return "ERROR "+e.getClass().getSimpleName()+"："+e.getMessage();}finally{if(temp!=null)temp.delete();}
 }
 @Override public synchronized String command(String cmd){
  if("S".equals(cmd)){stop();return "OK";}
  if(child==null||!child.isAlive()){String s="ERROR 转发进程已结束";try{if(output!=null&&output.ready()){String l=output.readLine();if(l!=null)s=l;}}catch(Exception ignored){}stop();return s;}
  try{
   if(cmd==null||cmd.length()>256||cmd.contains("\n")||cmd.contains("\r"))return "ERROR 无效控制命令";
   send(cmd);if("H".equals(cmd))return "OK";String r=read(5000);if(r.startsWith("ERROR"))stop();return r;
  }catch(Throwable e){stop();return "ERROR "+e.getMessage();}
 }
 @Override public synchronized void destroy(){stop();System.exit(0);}
}
