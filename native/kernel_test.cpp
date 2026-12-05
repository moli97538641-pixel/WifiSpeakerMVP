#include "remap.hpp"
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <sys/prctl.h>
#include <unistd.h>
#include <fcntl.h>
#include <dirent.h>
#include <poll.h>
#include <signal.h>
#include <cerrno>
#include <cstring>
#include <iostream>
#include <stdexcept>
#include <string>
#include <vector>
#include <chrono>
#include <thread>
using namespace tmapping;
using Clock=std::chrono::steady_clock;
void require(bool ok,const char* m){if(!ok)throw std::runtime_error(std::string(m)+": "+strerror(errno));}
struct Fd{int fd=-1;explicit Fd(int n=-1):fd(n){}~Fd(){if(fd>=0)close(fd);}Fd(const Fd&)=delete;Fd&operator=(const Fd&)=delete;};
void absAxis(int fd,int code,int low,int high){require(ioctl(fd,UI_SET_ABSBIT,code)==0,"axis bit");uinput_abs_setup a{};a.code=code;a.absinfo.minimum=low;a.absinfo.maximum=high;require(ioctl(fd,UI_ABS_SETUP,&a)==0,"axis setup");}
int createSource(){int fd=open("/dev/uinput",O_WRONLY|O_CLOEXEC);require(fd>=0,"open /dev/uinput");require(ioctl(fd,UI_SET_EVBIT,EV_ABS)==0&&ioctl(fd,UI_SET_EVBIT,EV_KEY)==0&&ioctl(fd,UI_SET_PROPBIT,INPUT_PROP_DIRECT)==0&&ioctl(fd,UI_SET_KEYBIT,BTN_TOUCH)==0,"device capabilities");
 absAxis(fd,ABS_MT_SLOT,0,9);absAxis(fd,ABS_MT_TRACKING_ID,0,65535);absAxis(fd,ABS_MT_POSITION_X,0,999);absAxis(fd,ABS_MT_POSITION_Y,0,1999);absAxis(fd,ABS_MT_PRESSURE,0,255);
 uinput_setup s{};s.id.bustype=BUS_VIRTUAL;s.id.vendor=0x7777;s.id.product=0x1111;strcpy(s.name,"TM Host Test Source");require(ioctl(fd,UI_DEV_SETUP,&s)==0&&ioctl(fd,UI_DEV_CREATE)==0,"create source");return fd;}
int find(const char* name){for(int i=0;i<50;i++){DIR* dir=opendir("/dev/input");if(dir){while(auto* e=readdir(dir)){if(strncmp(e->d_name,"event",5))continue;std::string p="/dev/input/"+std::string(e->d_name);int f=open(p.c_str(),O_RDONLY|O_NONBLOCK|O_CLOEXEC);if(f<0)continue;char n[256]{};if(ioctl(f,EVIOCGNAME(sizeof(n)),n)>=0&&!strcmp(n,name)){closedir(dir);return f;}close(f);}closedir(dir);}usleep(100000);}throw std::runtime_error(std::string("device not found: ")+name);}
struct Child{
 pid_t pid=-1;Fd in,out;
 explicit Child(const char* exe){int a[2],b[2];require(pipe2(a,O_CLOEXEC)==0&&pipe2(b,O_CLOEXEC)==0,"pipes");pid=fork();require(pid>=0,"fork");if(pid==0){dup2(a[0],STDIN_FILENO);dup2(b[1],STDOUT_FILENO);close(a[0]);close(a[1]);close(b[0]);close(b[1]);execl(exe,exe,"1000","2000","0","700","100","900","300","500","1500",nullptr);_exit(127);}close(a[0]);close(b[1]);in.fd=a[1];out.fd=b[0];}
 ~Child(){if(pid>0){kill(pid,SIGKILL);waitpid(pid,nullptr,0);}}
 void command(const char* s){std::string line=std::string(s)+"\n";require(write(in.fd,line.data(),line.size())==ssize_t(line.size()),"send command");}
 std::string line(){std::string s;auto end=Clock::now()+std::chrono::seconds(6);while(Clock::now()<end){pollfd p{out.fd,POLLIN,0};if(poll(&p,1,100)<=0)continue;char c;if(read(out.fd,&c,1)!=1)break;if(c=='\n')return s;s+=c;}throw std::runtime_error("child response missing: "+s);}
 void expect(const char* s){auto got=line();if(got!=s)throw std::runtime_error("expected "+std::string(s)+", got "+got);}
 void waitExit(){for(int i=0;i<70;i++){int status;pid_t r=waitpid(pid,&status,WNOHANG);if(r==pid){pid=-1;return;}usleep(100000);}throw std::runtime_error("child failed to exit");}
};
input_event a(int c,int v){return event(EV_ABS,c,v);}input_event k(int v){return event(EV_KEY,BTN_TOUCH,v);}input_event syn(){return event(EV_SYN,SYN_REPORT,0);}
void send(int fd,std::initializer_list<input_event> es){std::vector<input_event> v(es);require(write(fd,v.data(),v.size()*sizeof(input_event))==ssize_t(v.size()*sizeof(input_event)),"write source");}
void drain(int fd){input_event es[256];while(read(fd,es,sizeof(es))>0){}}
bool pending(int fd,int ms){pollfd p{fd,POLLIN,0};return poll(&p,1,ms)>0&&(p.revents&POLLIN);}
struct SlotState{int x=0,y=0,id=-1,pressure=0;};
struct Sink{int slot=0;SlotState s[10]{};void consume(int fd){auto deadline=Clock::now()+std::chrono::seconds(2);while(Clock::now()<deadline){if(!pending(fd,100))continue;input_event es[256];ssize_t z=read(fd,es,sizeof(es));if(z<=0)continue;bool done=false;for(size_t i=0;i<size_t(z)/sizeof(input_event);i++){auto e=es[i];if(e.type==EV_SYN&&e.code==SYN_REPORT){done=true;continue;}if(e.type!=EV_ABS)continue;if(e.code==ABS_MT_SLOT){require(e.value>=0&&e.value<10,"valid slot");slot=e.value;}else if(e.code==ABS_MT_TRACKING_ID)s[slot].id=e.value;else if(e.code==ABS_MT_POSITION_X)s[slot].x=e.value;else if(e.code==ABS_MT_POSITION_Y)s[slot].y=e.value;else if(e.code==ABS_MT_PRESSURE)s[slot].pressure=e.value;}if(done)return;}throw std::runtime_error("virtual SYN_REPORT timeout");}};
int main(int argc,char**argv){if(argc!=2)return 2;try{
 Fd source(createSource());Fd physical(find("TM Host Test Source"));drain(physical.fd);
 {
  Child child(argv[1]);child.expect("READY");Fd output(find("TouchMap virtual touch"));child.command("G");child.expect("ACTIVE");drain(output.fd);child.command("C");child.expect("OK");Sink sink;
  send(source.fd,{k(1),a(ABS_MT_SLOT,0),a(ABS_MT_TRACKING_ID,10),a(ABS_MT_POSITION_X,200),a(ABS_MT_POSITION_Y,1300),a(ABS_MT_PRESSURE,71),syn()});sink.consume(output.fd);require(sink.s[0].id==10&&sink.s[0].x==200&&sink.s[0].y==1300&&sink.s[0].pressure==71,"first contact passthrough");
  send(source.fd,{a(ABS_MT_SLOT,1),a(ABS_MT_TRACKING_ID,11),a(ABS_MT_POSITION_X,650),a(ABS_MT_POSITION_Y,600),syn()});sink.consume(output.fd);
  send(source.fd,{a(ABS_MT_SLOT,2),a(ABS_MT_TRACKING_ID,12),a(ABS_MT_POSITION_X,800),a(ABS_MT_POSITION_Y,200),syn()});sink.consume(output.fd);require(sink.s[2].id==12&&sink.s[2].x==500&&sink.s[2].y==1500,"mapped down");
  for(int i=1;i<=100;i++){if(i%10==0)child.command("H");send(source.fd,{a(ABS_MT_SLOT,0),a(ABS_MT_POSITION_X,200+i),a(ABS_MT_SLOT,1),a(ABS_MT_POSITION_Y,600+i),a(ABS_MT_SLOT,2),a(ABS_MT_POSITION_Y,200-i),syn()});sink.consume(output.fd);require(sink.s[0].id==10&&sink.s[0].x==200+i&&sink.s[0].y==1300&&sink.s[1].id==11&&sink.s[1].x==650&&sink.s[1].y==600+i&&sink.s[2].id==12&&sink.s[2].x==500&&sink.s[2].y==1500-i,"three finger frame");}
  // Simulate a busy controller: v2.0 would have stopped after four seconds.
  child.command("H");std::this_thread::sleep_for(std::chrono::milliseconds(5500));
  send(source.fd,{a(ABS_MT_SLOT,0),a(ABS_MT_POSITION_X,351),a(ABS_MT_SLOT,1),a(ABS_MT_POSITION_Y,751),a(ABS_MT_SLOT,2),a(ABS_MT_POSITION_Y,80),syn()});
  sink.consume(output.fd);require(sink.s[0].id==10&&sink.s[0].x==351&&sink.s[1].id==11&&sink.s[1].y==751&&sink.s[2].id==12&&sink.s[2].y==1380,"survive 5.5s control scheduling delay without contact loss");
  child.command("H");
  require(!pending(physical.fd,10),"physical observer must not get grabbed events");
  send(source.fd,{a(ABS_MT_TRACKING_ID,-1),syn()});sink.consume(output.fd);require(sink.s[2].id==-1&&sink.s[0].id==10&&sink.s[1].id==11,"mapped release preserves other contacts");
  send(source.fd,{a(ABS_MT_SLOT,0),a(ABS_MT_TRACKING_ID,-1),a(ABS_MT_SLOT,1),a(ABS_MT_TRACKING_ID,-1),k(0),syn()});sink.consume(output.fd);
  child.command("S");child.waitExit();
  drain(physical.fd);
  send(source.fd,{k(1),a(ABS_MT_SLOT,0),a(ABS_MT_TRACKING_ID,20),a(ABS_MT_POSITION_X,300),a(ABS_MT_POSITION_Y,1000),syn()});require(pending(physical.fd,1000),"physical restored after stop");drain(physical.fd);
  send(source.fd,{a(ABS_MT_TRACKING_ID,-1),k(0),syn()});drain(physical.fd);
 }
 {
  Child child(argv[1]);child.expect("READY");Fd output(find("TouchMap virtual touch"));child.command("G");child.expect("ACTIVE");child.waitExit();
  drain(physical.fd);
  send(source.fd,{k(1),a(ABS_MT_SLOT,0),a(ABS_MT_TRACKING_ID,21),a(ABS_MT_POSITION_X,400),a(ABS_MT_POSITION_Y,1000),syn()});require(pending(physical.fd,1000),"physical restored after lease timeout");
  send(source.fd,{a(ABS_MT_TRACKING_ID,-1),k(0),syn()});
 }
 {
  Child child(argv[1]);child.expect("READY");Fd output(find("TouchMap virtual touch"));child.command("G");child.expect("ACTIVE");child.command("C");child.expect("OK");
  // Real controller exit closes the command pipe, independent of heartbeat timeout.
  close(child.in.fd);child.in.fd=-1;child.waitExit();
  drain(physical.fd);send(source.fd,{k(1),a(ABS_MT_SLOT,0),a(ABS_MT_TRACKING_ID,22),a(ABS_MT_POSITION_X,420),a(ABS_MT_POSITION_Y,1000),syn()});require(pending(physical.fd,1000),"physical restored on controller pipe loss");drain(physical.fd);
  send(source.fd,{a(ABS_MT_TRACKING_ID,-1),k(0),syn()});
 }
 ioctl(source.fd,UI_DEV_DESTROY);std::cout<<"PASS: real Linux uinput + evdev grab; 100 three-finger frames, preserved IDs/pressure, normal release, 5.5s confirmed heartbeat delay, controller pipe loss and watchdog fail-open.\n";return 0;
 }catch(const std::exception&e){std::cerr<<"FAIL: "<<e.what()<<"\n";return 1;}}
