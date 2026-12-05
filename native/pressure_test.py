# Bounded host workload; not an Android LMK test.
import multiprocessing as mp
import os, signal, time
def load():
    b = bytearray(128 * 1024 * 1024)
    for i in range(0, len(b), 4096):
        b[i] = 1
    x = 7
    while True:
        x = (x * 1664525 + 1013904223) & 0xffffffff
        b[(x % (len(b)//4096)) * 4096] = x & 255
def main():
    children = [mp.Process(target=load, daemon=True) for _ in range(min(4, max(2, os.cpu_count() or 2)))]
    def stop(*_):
        for p in children:
            if p.is_alive(): p.terminate()
        for p in children: p.join(2)
        raise SystemExit(0)
    signal.signal(signal.SIGTERM, stop)
    for p in children: p.start()
    print(f"Host pressure: {len(children)} CPU workers, {len(children)*128} MiB bounded allocation", flush=True)
    try:
        while True: time.sleep(1)
    finally: stop()
if __name__ == "__main__": main()
