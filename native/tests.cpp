#include "remap.hpp"
#include <cassert>
#include <iostream>
#include <map>
#include <random>
using namespace tmapping;
using E=input_event;
struct Seen{int x=0,y=0,id=-1,pressure=0;};
struct Sink{int slot=0;Seen s[16]{};void feed(const std::vector<E>& es){for(auto e:es){if(e.type!=EV_ABS)continue;if(e.code==ABS_MT_SLOT)slot=e.value;else if(e.code==ABS_MT_POSITION_X)s[slot].x=e.value;else if(e.code==ABS_MT_POSITION_Y)s[slot].y=e.value;else if(e.code==ABS_MT_TRACKING_ID)s[slot].id=e.value;else if(e.code==ABS_MT_PRESSURE)s[slot].pressure=e.value;}}};
E a(int c,int v){return event(EV_ABS,c,v);}E syn(){return event(EV_SYN,SYN_REPORT,0);}
void check(Remapper& r,Sink& s,std::initializer_list<E> in){std::vector<E> out;assert(r.frame(std::vector<E>(in),out));assert(out.back().type==EV_SYN&&out.back().code==SYN_REPORT);s.feed(out);}
int main(){
 for(int rot=0;rot<4;rot++){
  for(int i=0;i<101;i++)for(int j=0;j<101;j++){Point p{i/100.,j/100.};auto q=natural(screen(p,rot),rot);assert(std::abs(q.x-p.x)<1e-10&&std::abs(q.y-p.y)<1e-10);}
 }
 Remapper r({0,999},{0,1999},10);r.map={1000,2000,0,700,100,900,300,500,1500,true};Sink s;
 check(r,s,{a(ABS_MT_SLOT,0),a(ABS_MT_TRACKING_ID,10),a(ABS_MT_POSITION_X,200),a(ABS_MT_POSITION_Y,1300),a(ABS_MT_PRESSURE,71),syn()});
 check(r,s,{a(ABS_MT_SLOT,1),a(ABS_MT_TRACKING_ID,11),a(ABS_MT_POSITION_X,650),a(ABS_MT_POSITION_Y,600),syn()});
 check(r,s,{a(ABS_MT_SLOT,2),a(ABS_MT_TRACKING_ID,12),a(ABS_MT_POSITION_X,800),a(ABS_MT_POSITION_Y,200),syn()});
 assert(s.s[0].id==10&&s.s[1].id==11&&s.s[2].id==12&&s.s[2].x==500&&s.s[2].y==1500&&s.s[0].pressure==71);
 for(int i=0;i<1000;i++){
  int x=200+i%101,y=1300+i%51,cam=650-i%30,dy=i%180;
  check(r,s,{a(ABS_MT_SLOT,0),a(ABS_MT_POSITION_X,x),a(ABS_MT_POSITION_Y,y),a(ABS_MT_SLOT,1),a(ABS_MT_POSITION_X,cam),a(ABS_MT_SLOT,2),a(ABS_MT_POSITION_Y,200-dy),syn()});
  assert(s.s[0].id==10&&s.s[0].x==x&&s.s[0].y==y&&s.s[1].id==11&&s.s[1].x==cam&&s.s[1].y==600&&s.s[2].id==12&&s.s[2].x==500&&s.s[2].y==1500-dy);
 }
 check(r,s,{a(ABS_MT_TRACKING_ID,-1),syn()});assert(s.s[2].id==-1&&s.s[0].id==10&&s.s[1].id==11);
 check(r,s,{a(ABS_MT_TRACKING_ID,13),a(ABS_MT_POSITION_X,100),a(ABS_MT_POSITION_Y,200),syn()});assert(s.s[2].id==13&&s.s[2].x==100&&s.s[2].y==200);
 check(r,s,{a(ABS_MT_SLOT,0),a(ABS_MT_TRACKING_ID,-1),a(ABS_MT_SLOT,1),a(ABS_MT_TRACKING_ID,-1),a(ABS_MT_SLOT,2),a(ABS_MT_TRACKING_ID,-1),syn()});assert(r.idle());
 // Reused slot with unchanged raw coordinates, new mapping offset still correct.
 check(r,s,{a(ABS_MT_TRACKING_ID,14),a(ABS_MT_POSITION_X,800),syn()});assert(s.s[2].x==500&&s.s[2].y==1500);
 r.map.enabled=false;check(r,s,{a(ABS_MT_POSITION_X,810),syn()});assert(s.s[2].x==510); // existing contact keeps its delta
 check(r,s,{a(ABS_MT_TRACKING_ID,-1),syn()});check(r,s,{a(ABS_MT_TRACKING_ID,15),syn()});assert(s.s[2].x==810&&s.s[2].y==200);
 // Landscape: raw (800,200) -> screen (200,199), target (1500,500).
 Remapper land({0,999},{0,1999},10);land.map={2000,1000,1,100,100,300,300,1500,500,true};Sink ls;
 check(land,ls,{a(ABS_MT_TRACKING_ID,42),a(ABS_MT_POSITION_X,800),a(ABS_MT_POSITION_Y,200),syn()});assert(ls.s[0].x==499&&ls.s[0].y==1500);
 check(land,ls,{a(ABS_MT_POSITION_X,850),syn()});assert(ls.s[0].x==549&&ls.s[0].y==1500);
 // A release and new contact within one hardware frame keeps the new tracking ID.
 check(r,s,{a(ABS_MT_TRACKING_ID,-1),a(ABS_MT_TRACKING_ID,16),a(ABS_MT_POSITION_X,800),a(ABS_MT_POSITION_Y,200),syn()});
 assert(s.s[2].id==16&&s.s[2].x==800&&s.s[2].y==200);
 // Coordinates clamp at physical range; invalid slot and SYN_DROPPED fail closed.
 check(land,ls,{a(ABS_MT_POSITION_X,999),a(ABS_MT_POSITION_Y,1999),syn()});assert(ls.s[0].y==1999);
 std::vector<E> out;assert(!land.frame({a(ABS_MT_SLOT,99),syn()},out));
 assert(!r.frame({event(EV_SYN,SYN_DROPPED,0),syn()},out));
 std::cout<<"PASS: four rotations, 1000 three-finger frames, press/drag/release, slot reuse, passthrough, clipping, malformed input.\n";
}
