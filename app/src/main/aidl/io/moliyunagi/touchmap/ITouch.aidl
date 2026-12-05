package io.moliyunagi.touchmap;
interface ITouch {
 boolean tap(float x, float y) = 0;
 boolean gesture(int action, float x, float y, int pointerId) = 1;
 String report() = 2;
 void destroy() = 16777114;
}
