package io.moliyunagi.touchmap;
interface ITouch {
 String prepare(String libraryPath, in int[] params, IBinder owner) = 0;
 String command(String command) = 1;
 void destroy() = 16777114;
}
