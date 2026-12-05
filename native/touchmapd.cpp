#include "remap.hpp"
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <poll.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <signal.h>
#include <cerrno>
#include <chrono>
#include <cstring>
#include <iostream>
#include <sstream>
#include <string>
#include <memory>
using namespace tmapping;
using Clock=std::chrono::steady_clock;
constexpr const char* VNAME="TouchMap virtual touch";
constexpr auto ACTIVE_LEASE=std::chrono::seconds(12);
constexpr auto TRIAL_LEASE=std::chrono::seconds(4);
struct FD{int f=-1;explicit FD(int x=-1):f(x){}~FD(){if(f>=0)close(f);}FD(const FD&)=delete;FD& operator=(const FD&)=delete;};
template<size_t N> bool bit(const std::array<unsigned char,N>& a,unsigned c){return c/8<N&&(a[c/8]&(1u<<(c%8)));}
struct Device{
 FD fd;std::string path,name;std::array<unsigned char,(ABS_MAX+8)/8> abs{};
 std::array<unsigned char,(KEY_MAX+8)/8> keys{};std::array<input_absinfo,ABS_MAX+1> info{};int n=0;
 explicit Device(int f):fd(f){}
};
bool allowedKey(int k){return k==BTN_TOUCH||k==BTN_TOOL_FINGER||k==BTN_TOOL_DOUBLETAP||k==BTN_TOOL_TRIPLETAP||k==BTN_TOOL_QUADTAP||k==BTN_TOOL_QUINTTAP||k==BTN_TOOL_PEN||k==BTN_TOOL_RUBBER||k==BTN_STYLUS||k==BTN_STYLUS2;}
bool allowedAbs(int k){return k==ABS_X||k==ABS_Y||k==ABS_PRESSURE||k==ABS_DISTANCE||k==ABS_TOOL_WIDTH||(k>=ABS_MT_SLOT&&k<=ABS_MT_TOOL_Y);}
std::unique_ptr<Device> source(const Mapping& m,std::string &error){
 DIR* dir=opendir("/dev/input");if(!dir){error="无法读取输入设备";return {};}
 std::vector<std::unique_ptr<Device>> found;
 while(auto* e=readdir(dir)){
  if(strncmp(e->d_name,"event",5)!=0)continue;
  std::string path=std::string("/dev/input/")+e->d_name;
  int f=open(path.c_str(),O_RDONLY|O_NONBLOCK|O_CLOEXEC);if(f<0)continue;
  auto d=std::make_unique<Device>(f);d->path=path;
  char name[256]{};if(ioctl(f,EVIOCGNAME(sizeof(name)),name)<0||strncmp(name,"TouchMap ",9)==0)continue;d->name=name;
  std::array<unsigned char,(INPUT_PROP_MAX+8)/8> prop{};
  if(ioctl(f,EVIOCGPROP(prop.size()),prop.data())<0||!bit(prop,INPUT_PROP_DIRECT)||bit(prop,INPUT_PROP_SEMI_MT))continue;
  if(ioctl(f,EVIOCGBIT(EV_ABS,d->abs.size()),d->abs.data())<0)continue;
  if(!bit(d->abs,ABS_MT_SLOT)||!bit(d->abs,ABS_MT_TRACKING_ID)||!bit(d->abs,ABS_MT_POSITION_X)||!bit(d->abs,ABS_MT_POSITION_Y))continue;
  bool valid=true;for(int k=0;k<=ABS_MAX;k++)if(bit(d->abs,k)&&allowedAbs(k)&&ioctl(f,EVIOCGABS(k),&d->info[k])<0){valid=false;break;}
  if(!valid)continue;
  const auto &sl=d->info[ABS_MT_SLOT],&x=d->info[ABS_MT_POSITION_X],&y=d->info[ABS_MT_POSITION_Y];d->n=sl.maximum+1;
  if(sl.minimum!=0||d->n<3||d->n>32||x.maximum<=x.minimum||y.maximum<=y.minimum)continue;
  const double raw=double(x.maximum-x.minimum)/double(y.maximum-y.minimum);
  const double expected=(m.rot%2)?double(m.h)/m.w:double(m.w)/m.h;
  if(std::abs(std::log(raw/expected))>.30)continue;
  ioctl(f,EVIOCGBIT(EV_KEY,d->keys.size()),d->keys.data());found.push_back(std::move(d));
 }
 closedir(dir);
 if(found.size()!=1){error=found.empty()?"未发现匹配的多点触摸屏":"检测到多个匹配触摸屏，安全起见不接管";return {};}
 return std::move(found[0]);
}
bool getslots(Device& d,int code,std::array<int,65>& vals){vals.fill(0);vals[0]=code;return ioctl(d.fd.f,EVIOCGMTSLOTS((d.n+1)*sizeof(int)),vals.data())>=0;}
bool idle(Device& d){std::array<int,65> ids{};if(!getslots(d,ABS_MT_TRACKING_ID,ids))return false;for(int i=1;i<=d.n;i++)if(ids[i]>=0)return false;return true;}
bool drain(int f){input_event es[128];for(int i=0;i<64;i++){ssize_t z=read(f,es,sizeof(es));if(z<0&&errno==EAGAIN)return true;if(z<=0)return false;}return false;}
bool createVirtual(Device& d,int u){
 if(ioctl(u,UI_SET_EVBIT,EV_ABS)<0||ioctl(u,UI_SET_PROPBIT,INPUT_PROP_DIRECT)<0)return false;
 for(int k=0;k<=ABS_MAX;k++)if(bit(d.abs,k)&&allowedAbs(k)){
  if(ioctl(u,UI_SET_ABSBIT,k)<0)return false;uinput_abs_setup a{};a.code=k;a.absinfo=d.info[k];if(k==ABS_MT_SLOT)a.absinfo.value=0;
  if(ioctl(u,UI_ABS_SETUP,&a)<0)return false;
 }
 bool keyType=false;for(int k=0;k<=KEY_MAX;k++)if(bit(d.keys,k)&&allowedKey(k)){if(!keyType){if(ioctl(u,UI_SET_EVBIT,EV_KEY)<0)return false;keyType=true;}if(ioctl(u,UI_SET_KEYBIT,k)<0)return false;}
 uinput_setup setup{};setup.id.bustype=BUS_VIRTUAL;setup.id.vendor=0x746d;setup.id.product=0x0200;setup.id.version=1;strncpy(setup.name,VNAME,sizeof(setup.name)-1);
 return ioctl(u,UI_DEV_SETUP,&setup)>=0&&ioctl(u,UI_DEV_CREATE)>=0;
}
struct Grab{Device& d;int u;bool held=false;~Grab(){if(held)ioctl(d.fd.f,EVIOCGRAB,0);ioctl(u,UI_DEV_DESTROY);}};
void say(const std::string &s){std::cout<<s<<std::endl;}
bool parse(std::istream& in,Mapping& m){return bool(in>>m.w>>m.h>>m.rot>>m.l>>m.t>>m.r>>m.b>>m.tx>>m.ty)&&m.valid();}
bool forward(int u,Device& d,const std::vector<input_event>& frame,std::vector<input_event>& filtered){
 filtered.clear();
 for(const auto &e:frame){if(e.type==EV_SYN||(e.type==EV_ABS&&allowedAbs(e.code)&&bit(d.abs,e.code))||(e.type==EV_KEY&&allowedKey(e.code)&&bit(d.keys,e.code)))filtered.push_back(e);}
 if(filtered.empty())return true;
 const size_t size=filtered.size()*sizeof(input_event);size_t done=0;
 auto deadline=Clock::now()+std::chrono::milliseconds(100);
 const char* bytes=reinterpret_cast<const char*>(filtered.data());
 while(done<size){
  ssize_t z=write(u,bytes+done,size-done);
  if(z>0){if(z%sizeof(input_event))return false;done+=size_t(z);continue;}
  if(z<0&&errno==EINTR){if(Clock::now()>=deadline)return false;continue;}
  if(z<0&&(errno==EAGAIN||errno==EWOULDBLOCK)){
   auto left=std::chrono::duration_cast<std::chrono::milliseconds>(deadline-Clock::now()).count();if(left<=0)return false;
   pollfd p{u,POLLOUT,0};int n=poll(&p,1,int(left));if(n<0&&errno==EINTR)continue;if(n<=0||(p.revents&(POLLERR|POLLHUP|POLLNVAL)))return false;continue;
  }
  return false;
 }
 return true;
}
int run(Mapping mapping){
 std::string error;auto d=source(mapping,error);if(!d){say("ERROR "+error);return 1;}
 FD u(open("/dev/uinput",O_WRONLY|O_NONBLOCK|O_CLOEXEC));if(u.f<0){say("ERROR 无法打开虚拟输入设备");return 1;}
 if(!createVirtual(*d,u.f)){say("ERROR 虚拟触摸屏创建失败，权限或驱动不支持");return 1;}
 Grab grab{*d,u.f};
 const auto x=d->info[ABS_MT_POSITION_X],y=d->info[ABS_MT_POSITION_Y];
 Remapper rem({x.minimum,x.maximum},{y.minimum,y.maximum},d->n);rem.map=mapping;
 std::vector<input_event> frame,out,filtered;frame.reserve(512);out.reserve(640);filtered.reserve(640);
 auto lease=Clock::now()+std::chrono::seconds(12),trial=Clock::time_point::max();
 bool confirmed=false;
 say("READY");
 std::string commands;
 while(true){
  auto now=Clock::now();if(now>trial){say("ERROR 安全试运行超时，已恢复原触摸屏");return 1;}
  pollfd p[2]={{STDIN_FILENO,POLLIN,0},{grab.held?d->fd.f:-1,POLLIN,0}};
  int r=poll(p,2,100);if(r<0){if(errno==EINTR)continue;return 1;}
  if(p[0].revents&(POLLHUP|POLLERR|POLLNVAL))return 0;
  if(p[0].revents&POLLIN){
   char buf[1024];ssize_t z=read(STDIN_FILENO,buf,sizeof(buf));if(z<=0)return 0;commands.append(buf,size_t(z));if(commands.size()>4096)return 1;
   size_t end;while((end=commands.find('\n'))!=std::string::npos){
    std::string line=commands.substr(0,end);commands.erase(0,end+1);std::istringstream in(line);char c=0;in>>c;
    if(c=='S')return 0;
    if(c=='H'){if(Clock::now()>trial){say("ERROR 安全试运行超时，已恢复原触摸屏");return 1;}lease=Clock::now()+(grab.held&&!confirmed?TRIAL_LEASE:ACTIVE_LEASE);continue;}
    if(c=='G'&&!grab.held){
     if(!idle(*d)||!drain(d->fd.f)){say("ERROR 请先松开所有手指");return 1;}
     if(ioctl(d->fd.f,EVIOCGRAB,1)<0){say("ERROR 独占触摸设备失败，系统不允许此操作");return 1;}grab.held=true;
     if(!drain(d->fd.f)||!idle(*d)){say("ERROR 接管时检测到触摸，已退出");return 1;}
     std::array<int,65> xs{},ys{};input_absinfo sl{};
     if(!getslots(*d,ABS_MT_POSITION_X,xs)||!getslots(*d,ABS_MT_POSITION_Y,ys)||ioctl(d->fd.f,EVIOCGABS(ABS_MT_SLOT),&sl)<0||sl.value<0||sl.value>=d->n){say("ERROR 读取触摸状态失败");return 1;}
     rem=Remapper({x.minimum,x.maximum},{y.minimum,y.maximum},d->n,sl.value);
     for(int i=0;i<d->n;i++)rem.seed(i,xs[i+1],ys[i+1]);
     // Align virtual device's selected MT slot with the source's current slot.
     input_event init[]={event(EV_ABS,ABS_MT_SLOT,sl.value),event(EV_SYN,SYN_REPORT,0)};
     if(write(u.f,init,sizeof(init))!=ssize_t(sizeof(init))){say("ERROR 初始化虚拟触摸失败");return 1;}
     rem.map=mapping;rem.map.enabled=false;trial=Clock::now()+std::chrono::seconds(10);lease=Clock::now()+TRIAL_LEASE;say("ACTIVE");continue;
    }
    if(c=='C'&&grab.held&&!confirmed){if(Clock::now()>trial){say("ERROR 安全试运行超时，已恢复原触摸屏");return 1;}confirmed=true;trial=Clock::time_point::max();lease=Clock::now()+ACTIVE_LEASE;rem.map.enabled=true;say("OK");continue;}
    if(c=='P'&&confirmed){rem.map.enabled=false;say("OK");continue;}
    if(c=='U'&&confirmed){Mapping next;if(!parse(in,next)){say("ERROR 映射参数无效");return 1;}next.enabled=true;rem.map=next;say("OK");continue;}
    say("ERROR 控制指令状态错误");return 1;
   }
  }
  if(Clock::now()>lease||Clock::now()>trial){say("ERROR 控制心跳超时，已恢复原触摸屏");return 1;}
  if(p[1].revents&(POLLHUP|POLLERR|POLLNVAL)){say("ERROR 实体触摸设备断开");return 1;}
  if(grab.held&&(p[1].revents&POLLIN)){
   input_event es[128];
   for(int batch=0;batch<8;batch++){
    ssize_t z=read(d->fd.f,es,sizeof(es));if(z<0&&errno==EAGAIN)break;if(z<0&&errno==EINTR)continue;if(z<=0||z%sizeof(input_event)){say("ERROR 读取触摸事件失败");return 1;}
    for(size_t i=0;i<size_t(z)/sizeof(input_event);i++){
     if(es[i].type==EV_SYN&&es[i].code==SYN_DROPPED){say("ERROR 输入队列丢失，已恢复原触摸屏");return 1;}
     frame.push_back(es[i]);if(frame.size()>2048){say("ERROR 输入帧异常");return 1;}
     if(es[i].type==EV_SYN&&es[i].code==SYN_REPORT){
      if(!rem.frame(frame,out)||!forward(u.f,*d,out,filtered)){say("ERROR 转发失败，已恢复原触摸屏");return 1;}frame.clear();
     }
    }
   }
  }
 }
}
int main(int argc,char** argv){
 if(argc!=10){say("ERROR 参数数量错误");return 2;}
 std::ostringstream s;for(int i=1;i<argc;i++)s<<argv[i]<<' ';std::istringstream in(s.str());Mapping m;if(!parse(in,m)){say("ERROR 映射参数无效");return 2;}
 signal(SIGPIPE,SIG_IGN);pid_t parent=getppid();prctl(PR_SET_PDEATHSIG,SIGTERM);if(getppid()!=parent)return 1;
 return run(m);
}
