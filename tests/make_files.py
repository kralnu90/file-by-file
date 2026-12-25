#!/usr/bin/env python3
"""Makes a folder of disposable files of known sizes, plus expected.json with the right answers.
Usage: python3 tests/make_files.py OUT [extra_photo_count]. Needs: pip install pillow numpy. Nothing real is ever used."""
import sys, os, json, random, time, hashlib, pathlib
import numpy as np
from PIL import Image, ImageDraw, ImageFilter
out=pathlib.Path(sys.argv[1]); extra=int(sys.argv[2]) if len(sys.argv)>2 else 0; DAY=86400; now=time.time(); random.seed(7); rng=np.random.default_rng(7)
exp={'files':{}}
def put(rel,data,days):
    p=out/rel; p.parent.mkdir(parents=True,exist_ok=True); p.write_bytes(data); os.utime(p,(now-days*DAY,)*2); exp['files'][rel]={'size':len(data),'days':days}
def photo(seed,w=1200,h=900,blur=0):
    r=random.Random(seed); im=Image.new('RGB',(w,h),tuple(r.randrange(60,220) for _ in range(3))); d=ImageDraw.Draw(im)
    for i in range(26):
        x,y=r.randrange(w),r.randrange(h); s=r.randrange(w//16,w//3); c=tuple(r.randrange(256) for _ in range(3)); (d.ellipse if i%2 else d.rectangle)([x-s//2,y-s//2,x+s//2,y+s//2],fill=c)
    for i in range(60): d.line([r.randrange(w),r.randrange(h),r.randrange(w),r.randrange(h)],fill=tuple(r.randrange(256) for _ in range(3)),width=2)
    return im.filter(ImageFilter.GaussianBlur(blur)) if blur else im
def jpg(im,q=88):
    import io; b=io.BytesIO(); im.save(b,'JPEG',quality=q); return b.getvalue()
def shot(seed):
    r=random.Random(seed); im=Image.new('RGB',(540,1170),'#f4f7ff'); d=ImageDraw.Draw(im); d.rectangle([0,0,540,90],fill=(r.randrange(200),90,180))
    for i in range(12): x=20 if r.random()<.5 else 160; d.rounded_rectangle([x,120+i*84,x+r.randrange(180,340),180+i*84],14,fill=(r.randrange(150,255),r.randrange(180,255),230))
    return jpg(im)
def blob(n,head=b''): # filler that isn't identical anywhere
    a=rng.integers(0,256,1<<20,dtype=np.uint8).tobytes(); return (head+a*(n//len(a)+1))[:n]
MP4=bytes.fromhex('000000186674797069736f6d0000020069736f6d69736f32')
cam='DCIM/Camera/'; wa='Pictures/WhatsApp Images/'; dl='Download/'; ss='Pictures/Screenshots/'
# exact duplicates: 6 groups, camera original + copies
for i in range(6):
    b=jpg(photo(100+i)); put(f'{cam}IMG_dup{i}.jpg',b,400+i); put(f'{wa}WA_dup{i}.jpg',b,390+i)
    if i<2: put(f'{dl}copy_dup{i}.jpg',b,380+i)
exp['duplicate_groups']=6; exp['duplicate_extras']=8
# lookalikes: 3 groups of a burst photo, a smaller copy and a brighter copy
from PIL import ImageEnhance
for i in range(3):
    p=photo(200+i); put(f'{cam}IMG_burst{i}_a.jpg',jpg(p),300+i); put(f'{cam}IMG_burst{i}_b.jpg',jpg(ImageEnhance.Brightness(p).enhance(1.06),80),300+i); put(f'{wa}small_burst{i}.jpg',jpg(p.resize((640,480))),299+i)
exp['similar_groups']=3
for i in range(24): put(f'{cam}IMG_{2000+i}.jpg',jpg(photo(300+i)),60+i*37)
for i in range(4): put(f'{cam}IMG_new{i}.jpg',jpg(photo(400+i)),i+1)
exp['recent']=4
for i in range(2): put(f'{cam}IMG_soft{i}.jpg',jpg(photo(500+i,blur=22)),200+i)
exp['blurry']=2
for i in range(3): put(f'{cam}IMG_fav{i}.jpg',jpg(photo(600+i)),500+i)
exp['favourites']=[f'{cam}IMG_fav{i}.jpg' for i in range(3)]
for i in range(20): put(f'{ss}Screenshot_{i:03}.jpg',shot(i),40+i*32)
exp['screenshots']={'year':sum(40+i*32>=365 for i in range(20)),'mid':sum(182<=40+i*32<365 for i in range(20)),'new':sum(40+i*32<182 for i in range(20))}
put('Movies/holiday_boulder.mp4',blob(620_000_000,MP4),250); put(f'{cam}VID_big.mp4',blob(140_000_000,MP4),210); put(f'{cam}VID_small.mp4',blob(12_000_000,MP4),100)
exp['video_huge']=[1,620_000_000]; exp['video_big']=[1,140_000_000]
put('Music/song.mp3',blob(4_000_000,b'ID3'),700)
for i in range(6): put(f'{dl}meme_{i}.jpg',jpg(photo(700+i,800,600)),200+i*50)
put(f'{dl}empty.jpg',b'',220)
for i in range(4): put(f'Documents/Bills/bill_{i}.pdf',b'%PDF-1.4\n'+blob(90_000+i*1000),300+i)
put('Documents/Bills/bill_0_copy.pdf',(out/'Documents/Bills/bill_0.pdf').read_bytes(),290); put('Documents/Bills/scan.jpg',jpg(photo(800)),310)
# files that really open, for the full-screen preview: a 12-megapixel photo, a 12-second video with a counter and a tone, a 3-page PDF and some text
import io; put(f'{dl}wide_view.jpg',jpg(photo(900).resize((4000,3000),Image.BICUBIC)),260); put(f'{dl}clip.mp4',(pathlib.Path(__file__).parent/'clip.mp4').read_bytes(),261)
def page(n): im=Image.new('RGB',(1240,1754),'white'); d=ImageDraw.Draw(im); d.rectangle([80,80,1160,220],fill=(90,60,160)); d.text((120,120),f'PAGE {n}',fill='white',font_size=80); [d.text((90,280+i*52),f'Line {i+1} of page {n}: a made-up document for testing.',fill='black',font_size=34) for i in range(26)]; return im
b=io.BytesIO(); page(1).save(b,'PDF',save_all=True,append_images=[page(2),page(3)],resolution=150); put(f'{dl}guide.pdf',b.getvalue(),262)
put(f'{dl}notes.txt','\n'.join(['Shopping for the test party']+[f'{i}. Item number {i}' for i in range(1,80)]).encode(),263)
base=jpg(photo(999,160,120))
for i in range(extra): put(f'DCIM/Bulk/B{i:05}.jpg',base+i.to_bytes(4,'big')*(1+i%50),40+i%900)
(out/'expected.json').write_text(json.dumps(exp)); print(len(exp['files']),'files,',sum(f['size'] for f in exp['files'].values()),'bytes')
