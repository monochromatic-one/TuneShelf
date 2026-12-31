import pathlib
from PIL import Image, ImageDraw
# simple generated icon: dark rounded square, accent disc + note-ish bars
import base64,io
img=Image.open(io.BytesIO(base64.b64decode(open('logo/icon.b64').read()))).convert('RGBA').resize((512,512))
for dname,s in {'mdpi':48,'hdpi':72,'xhdpi':96,'xxhdpi':144,'xxxhdpi':192}.items():
    p=pathlib.Path(f'android/app/src/main/res/mipmap-{dname}'); p.mkdir(parents=True,exist_ok=True)
    img.resize((s,s)).save(p/'ic_launcher.png'); img.resize((s,s)).save(p/'ic_launcher_round.png')
    fg=int(s*108/48); img.resize((fg,fg)).save(p/'ic_launcher_foreground.png')
for name,(w,h) in {'drawable':(480,800),'drawable-port-mdpi':(320,480),'drawable-port-hdpi':(480,800),'drawable-port-xhdpi':(720,1280),'drawable-port-xxhdpi':(960,1600),'drawable-port-xxxhdpi':(1280,1920),'drawable-land-mdpi':(480,320),'drawable-land-hdpi':(800,480),'drawable-land-xhdpi':(1280,720),'drawable-land-xxhdpi':(1600,960),'drawable-land-xxxhdpi':(1920,1280)}.items():
    p=pathlib.Path(f'android/app/src/main/res/{name}'); p.mkdir(parents=True,exist_ok=True)
    bg=Image.new('RGBA',(w,h),(11,11,18,255)); ic=img.resize((min(w,h)//3,)*2)
    bg.alpha_composite(ic,((w-ic.width)//2,(h-ic.height)//2)); bg.save(p/'splash.png')
print('icons done')
