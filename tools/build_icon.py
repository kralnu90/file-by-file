#!/usr/bin/env python3
"""Draws the launcher icon as pixel art and writes app/src/main/res/drawable/ic_front.xml. No other tools needed."""
import pathlib
N=54; g={}
def r(x,y,w,h,c):
    for j in range(y,y+h):
        for i in range(x,x+w): g[i,j]=c
INK,CREAM='#2B1D3A','#FFF1D6'
# polaroid
r(15,12,15,18,INK); r(16,13,13,16,'#FFFBF0'); r(17,14,11,10,INK); r(18,15,9,8,'#9FE0F5'); r(18,20,9,3,'#3FA856'); r(23,16,3,3,'#F8C53A')
# film
r(28,15,13,16,INK); r(31,17,7,12,'#E0483F')
for y in range(17,30,4): r(29,y,1,2,CREAM); r(39,y,1,2,CREAM)
r(33,20,1,5,CREAM); r(34,21,1,3,CREAM); r(35,22,1,1,CREAM)
# bin in front
for y in range(27,44):
    k=(y-27)//5; r(14+k,y,26-2*k,1,INK); r(15+k,y,24-2*k,1,'#7F9CC0')
r(12,25,30,4,INK); r(13,26,28,2,'#B7CCE4'); r(16,43,22,1,INK)
for x in (20,26,32): r(x,31,2,10,'#5B78A0')
runs={}
for y in range(N):
    x=0
    while x<N:
        c=g.get((x,y))
        if not c: x+=1; continue
        s=x
        while g.get((x,y))==c: x+=1
        runs.setdefault(c,[]).append(f'M{s},{y}h{x-s}v1h-{x-s}z')
out=f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="{N}" android:viewportHeight="{N}">\n'+''.join(f'    <path android:fillColor="{c}" android:pathData="{"".join(p)}"/>\n' for c,p in runs.items())+'</vector>\n'
pathlib.Path(__file__).resolve().parent.parent.joinpath('app/src/main/res/drawable/ic_front.xml').write_text(out)
