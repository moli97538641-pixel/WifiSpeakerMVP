#pragma once
#include <linux/input.h>
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <vector>
namespace tmapping {
inline input_event event(unsigned short type,unsigned short code,int value){input_event e{};e.type=type;e.code=code;e.value=value;return e;}
struct Range { int lo,hi; double norm(int v)const{return double(v-lo)/double(hi-lo);} int raw(double v)const{return int(std::llround(lo+std::clamp(v,0.0,1.0)*double(hi-lo)));} int clip(int64_t v)const{return int(std::clamp(v,int64_t(lo),int64_t(hi)));}};
struct Point{double x,y;};
inline Point screen(Point p,int r){switch(r){case 1:return {p.y,1-p.x};case 2:return {1-p.x,1-p.y};case 3:return {1-p.y,p.x};default:return p;}}
inline Point natural(Point p,int r){return screen(p,(4-r)%4);}
struct Mapping{
 int w=0,h=0,rot=0,l=0,t=0,r=0,b=0,tx=0,ty=0;bool enabled=false;
 bool valid()const{return w>1&&h>1&&rot>=0&&rot<4&&l>=0&&t>=0&&r>l&&b>t&&r<=w&&b<=h&&tx>=0&&ty>=0&&tx<w&&ty<h&&!(tx>=l&&tx<r&&ty>=t&&ty<b);}
};
struct Slot{int id=-1,x=0,y=0,dx=0,dy=0;bool fresh=false,changed=false;int changes=0;};
class Remapper{
 Range rx,ry;int n,cur;std::array<Slot,64> slots{};
public:
 Mapping map;
 Remapper(Range x,Range y,int count,int current=0):rx(x),ry(y),n(count),cur(current){}
 void seed(int i,int x,int y){if(i>=0&&i<n){slots[i].x=x;slots[i].y=y;}}
 bool idle()const{for(int i=0;i<n;i++)if(slots[i].id>=0)return false;return true;}
 // One complete Linux MT-B frame. Change only selected contact's position.
 bool frame(const std::vector<input_event>& in,std::vector<input_event>& out){
  out.clear();if(n<1||n>64||cur<0||cur>=n||in.empty()||in.back().type!=EV_SYN||in.back().code!=SYN_REPORT)return false;
  const int first=cur;
  for(int i=0;i<n;i++){slots[i].fresh=slots[i].changed=false;slots[i].changes=0;}
  for(const auto &e:in){
   if(e.type==EV_SYN&&e.code==SYN_DROPPED)return false;
   if(e.type!=EV_ABS)continue;
   if(e.code==ABS_MT_SLOT){if(e.value<0||e.value>=n)return false;cur=e.value;continue;}
   auto &s=slots[cur];
   if(e.code==ABS_MT_TRACKING_ID){
    if(++s.changes>1)return false;
    s.id=e.value;s.fresh=e.value>=0;s.dx=s.dy=0;s.changed|=s.fresh;
   }else if(e.code==ABS_MT_POSITION_X){s.x=e.value;s.changed=true;}
   else if(e.code==ABS_MT_POSITION_Y){s.y=e.value;s.changed=true;}
  }
  for(int i=0;i<n;i++){
   auto &s=slots[i];if(!s.fresh||!map.enabled||!map.valid())continue;
   Point p=screen({rx.norm(s.x),ry.norm(s.y)},map.rot);
   const double x=p.x*(map.w-1),y=p.y*(map.h-1);
   if(x>=map.l&&x<map.r&&y>=map.t&&y<map.b){
    Point target=natural({double(map.tx)/(map.w-1),double(map.ty)/(map.h-1)},map.rot);
    s.dx=rx.raw(target.x)-s.x;s.dy=ry.raw(target.y)-s.y;
   }
  }
  int emitted=first;
  for(const auto &e:in){
   if(e.type==EV_SYN&&e.code==SYN_REPORT)continue;
   if(e.type==EV_ABS&&e.code==ABS_MT_SLOT)emitted=e.value;
   if(e.type==EV_ABS&&(e.code==ABS_MT_POSITION_X||e.code==ABS_MT_POSITION_Y))continue;
   out.push_back(e);
  }
  for(int i=0;i<n;i++){const auto &s=slots[i];if(!s.changed||s.id<0)continue;
   if(emitted!=i){out.push_back(event(EV_ABS,ABS_MT_SLOT,i));emitted=i;}
   out.push_back(event(EV_ABS,ABS_MT_POSITION_X,rx.clip(int64_t(s.x)+s.dx)));
   out.push_back(event(EV_ABS,ABS_MT_POSITION_Y,ry.clip(int64_t(s.y)+s.dy)));
  }
  if(emitted!=cur)out.push_back(event(EV_ABS,ABS_MT_SLOT,cur));
  out.push_back(in.back());return true;
 }
};
}
