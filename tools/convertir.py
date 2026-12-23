"""Convierte los .bbmodel de modelos/ en el resource pack (carpeta resourcepack/).
Uso: python3 tools/convertir.py   (necesita Pillow)"""
import json,base64,io,itertools,os,shutil
from PIL import Image
S=0.5
AX={'x':0,'y':1,'z':2}
NORMAL={'east':(1,0,0),'west':(-1,0,0),'up':(0,1,0),'down':(0,-1,0),'south':(0,0,1),'north':(0,0,-1)}
BYN={v:k for k,v in NORMAL.items()}
# esquinas de cada cara en orden: arriba-izq, arriba-der, abajo-der, abajo-izq (vista desde fuera)
CORN={'north':[(1,1,0),(0,1,0),(0,0,0),(1,0,0)],'south':[(0,1,1),(1,1,1),(1,0,1),(0,0,1)],
'west':[(0,1,0),(0,1,1),(0,0,1),(0,0,0)],'east':[(1,1,1),(1,1,0),(1,0,0),(1,0,1)],
'up':[(0,1,0),(1,1,0),(1,1,1),(0,1,1)],'down':[(0,0,1),(1,0,1),(1,0,0),(0,0,0)]}

def rot90(p,axis):
    x,y,z=p
    return {'x':(x,-z,y),'y':(z,y,-x),'z':(-y,x,z)}[axis]

def cuarto(fr,to,faces,origin,axis):
    """Gira 90 grados un cubo moviendo sus vertices y caras."""
    g=lambda p:tuple(a+b for a,b in zip(rot90([p[i]-origin[i] for i in range(3)],axis),origin))
    a,b=g(fr),g(to)
    nf=[min(a[i],b[i]) for i in range(3)]; nt=[max(a[i],b[i]) for i in range(3)]
    out={}
    for name,f in faces.items():
        nn=BYN[tuple(rot90(NORMAL[name],axis))]
        viejo=[g([to[i] if c[i] else fr[i] for i in range(3)]) for c in CORN[name]]
        nuevo=[[nt[i] if c[i] else nf[i] for i in range(3)] for c in CORN[nn]]
        k=next(i for i in range(4) if all(abs(viejo[0][j]-nuevo[i][j])<1e-6 for j in range(3)))
        out[nn]={**f,'rotation':(f.get('rotation',0)+90*k)%360}
    return nf,nt,out

def elemento(e,off,pivot,tw,th,liso):
    fr,to=list(e['from']),list(e['to'])
    inf=e.get('inflate',0) or 0
    fr=[v-inf for v in fr]; to=[v+inf for v in to]
    faces={k:dict(v) for k,v in e['faces'].items() if v.get('texture') is not None}
    origin=e.get('origin',[0,0,0]); rot=e.get('rotation') or [0,0,0]
    # el formato de items solo admite un eje: se usa el giro principal
    i=max(range(3),key=lambda k:abs(rot[k])); axis='xyz'[i]; ang=rot[i]
    while ang>45: fr,to,faces=cuarto(fr,to,faces,origin,axis); ang-=90
    while ang<-45:
        for _ in range(3): fr,to,faces=cuarto(fr,to,faces,origin,axis)
        ang+=90
    m=lambda p:[round(S*(p[k]-pivot[k])+off[k],4) for k in range(3)]
    o={'from':m(fr),'to':m(to),'faces':{}}
    assert all(-16<=v<=32 for v in o['from']+o['to']),(e['name'],o)
    for k,f in faces.items():
        uv=f['uv']
        if liso: uv=liso
        o['faces'][k]={'uv':[round(uv[0]*16/tw,4),round(uv[1]*16/th,4),round(uv[2]*16/tw,4),round(uv[3]*16/th,4)],'texture':'#0'}
        if f.get('rotation'): o['faces'][k]['rotation']=f['rotation']
    if abs(ang)>1e-6: o['rotation']={'origin':m(origin),'axis':axis,'angle':round(ang,3)}
    return o

P='resourcepack/assets/casino'
def escribir(ruta,dato):
    os.makedirs(os.path.dirname(ruta),exist_ok=True); json.dump(dato,open(ruta,'w'))

def modelo(nombre,els,tex,display):
    escribir(f'{P}/models/item/{nombre}.json',{'textures':{'0':f'casino:item/{tex}','particle':f'casino:item/{tex}'},'elements':els,'display':display})
    escribir(f'{P}/items/{nombre}.json',{'model':{'type':'minecraft:model','model':f'casino:item/{nombre}'}})

def textura(d,nombre,parche=False):
    img=Image.open(io.BytesIO(base64.b64decode(d['textures'][0]['source'].split(',')[1]))).convert('RGBA')
    if parche:
        for x in range(248,256):
            for y in range(248,256): img.putpixel((x,y),(240,232,214,255))
    os.makedirs(f'{P}/textures/item',exist_ok=True); img.save(f'{P}/textures/item/{nombre}.png')

shutil.rmtree('resourcepack',ignore_errors=True)
d=json.load(open('modelos/lucky-sevens-slot-machine.bbmodel'))
tw,th=d['resolution']['width'],d['resolution']['height']
textura(d,'maquina',parche=True)
palanca=lambda n:n.startswith('lever_arm') or n.startswith('lever_knob')
cab=[];pal=[]
for e in d['elements']:
    n=e['name']
    if palanca(n): pal.append(elemento(e,(8,8,8),(12.6,20,2),tw,th,None))
    else: cab.append(elemento(e,(8,0,8),(0,0,0),tw,th,[249,249,255,255] if n.startswith('reel') and n.endswith('_glow') else None))
gui={'gui':{'rotation':[20,200,0],'scale':[0.6,0.6,0.6],'translation':[0,-3,0]},'ground':{'scale':[0.4,0.4,0.4]}}
modelo('maquina',cab,'maquina',gui)
modelo('palanca',pal,'maquina',{})

c=json.load(open('modelos/moneda_casino.bbmodel'))
textura(c,'moneda')
S=1
modelo('moneda',[elemento(e,(8,0,8),(0,0,0),32,32,None) for e in c['elements']],'moneda',
  {'gui':{'scale':[1.25,1.25,1.25]},'ground':{'scale':[0.5,0.5,0.5]},
   'thirdperson_righthand':{'scale':[0.45,0.45,0.45]},'firstperson_righthand':{'scale':[0.6,0.6,0.6]}})
S=0.5
t=json.load(open('modelos/estatua_casino.bbmodel'))
textura(t,'estatua')
modelo('estatua',[elemento(e,(8,0,8),(0,0,0),64,64,None) for e in t['elements']],'estatua',gui)
# ---------- ruleta ----------
import math
from PIL import ImageDraw
r=json.load(open('modelos/ruleta.bbmodel'))
textura(r,'ruleta')
def media_vuelta(e):
    """El frente de la ruleta mira al sur: se gira 180 grados como los demas modelos."""
    fr,to,faces=e['from'],e['to'],e['faces']
    for _ in range(2): fr,to,faces=cuarto(fr,to,faces,(0,0,0),'y')
    o=e.get('origin',[0,0,0])
    return {**e,'from':fr,'to':to,'faces':faces,'origin':[-o[0],o[1],-o[2]]}
PIVOTE=(0,20,-0.8)
soporte=[];rueda=[]
for e in r['elements']:
    n=e['name']
    if n=='roulette_disc': continue
    if n.startswith('peg_') or n.startswith('wheel_'): rueda.append(elemento(media_vuelta(e),(8,8,8),PIVOTE,256,256,None))
    else: soporte.append(elemento(media_vuelta(e),(8,0,8),(0,0,0),256,256,None))
modelo('ruleta_soporte',soporte,'ruleta',gui)

N,T,C=8,128,64
def png(img,nombre): img.save(f'{P}/textures/item/{nombre}.png')
def cara(z,tex,lado='north',tinte=None):
    f={'uv':[0,0,16,16],'texture':tex}
    if tinte is not None: f['tintindex']=tinte
    return {'from':[0,0,z],'to':[16,16,z],'faces':{lado:f}}
def angulo(x,y):  # grados en sentido horario desde arriba
    return math.degrees(math.atan2(x+0.5-C,C-(y+0.5)))%360
texturas={'r':'casino:item/ruleta','particle':'casino:item/ruleta'}
capas=[]
for i in range(N):
    img=Image.new('RGBA',(T,T),(0,0,0,0))
    for x in range(T):
        for y in range(T):
            d=math.hypot(x+0.5-C,y+0.5-C)
            if d<=60 and int(((angulo(x,y)+22.5)%360)//45)==i:
                v=255 if d<52 else 215
                if (x+y)%6<2: v-=14
                img.putpixel((x,y),(v,v,v,255))
    png(img,f'sector{i}'); texturas[f's{i}']=f'casino:item/sector{i}'
    capas.append(cara(7.85,f'#s{i}',tinte=i))
borde=Image.new('RGBA',(T,T),(0,0,0,0)); d=ImageDraw.Draw(borde)
for i in range(N):
    a=math.radians(i*45+22.5); d.line([C,C,C+60*math.sin(a),C-60*math.cos(a)],fill=(244,194,52,255),width=2)
d.ellipse([2,2,125,125],outline=(244,194,52,255),width=5)
d.ellipse([1,1,126,126],outline=(150,92,14,255),width=1)
png(borde,'borde'); texturas['b']='casino:item/borde'
capas.append(cara(7.84,'#b'))
dorso=Image.open(f'{P}/textures/item/ruleta.png').crop((128,0,256,128)); png(dorso,'dorso'); texturas['d']='casino:item/dorso'
capas.append(cara(8.1,'#d','south'))
escribir(f'{P}/models/item/ruleta_rueda.json',{'textures':texturas,'elements':capas+rueda,'display':gui})

# carteles: un modelo por casilla y premio
FUENTE={'0':'111101101101111','1':'010110010010111','2':'111001111100111','3':'111001111001111','4':'101101111001001',
'5':'111100111001111','x':'000101010101000'}
MULT=[0,1,2,3,4,5,10,20,50,100]
def cartel(texto):
    k=2
    img=Image.new('RGBA',(len(texto)*4*k+k,7*k),(0,0,0,0)); d=ImageDraw.Draw(img)
    for color,despl in (((40,10,10,255),1),((255,255,255,255),0)):
        for n,ch in enumerate(texto):
            for p,bit in enumerate(FUENTE[ch]):
                if bit!='1': continue
                x=k+(n*4+p%3)*k+despl*2; y=k+(p//3)*k+despl*2
                d.rectangle([x,y,x+k-1,y+k-1],fill=color)
    return img
for i in range(N):
    for m in MULT:
        c=cartel(f'x{m}'); img=Image.new('RGBA',(T,T),(0,0,0,0))
        img.alpha_composite(c,(C-c.width//2,C-42-c.height//2))
        img=img.rotate(-i*45,resample=Image.NEAREST,center=(C,C))
        nombre=f'cartel{i}_x{m}'; png(img,nombre)
        escribir(f'{P}/models/item/{nombre}.json',{'textures':{'0':f'casino:item/{nombre}','particle':f'casino:item/{nombre}'},
          'elements':[cara(7.83,'#0')],'display':gui})
def ref(n): return {'type':'minecraft:model','model':f'casino:item/{n}'}
base={**ref('ruleta_rueda'),'tints':[{'type':'minecraft:custom_model_data','index':i,'default':-1} for i in range(N)]}
carteles=[{'type':'minecraft:select','property':'minecraft:custom_model_data','index':i,
  'cases':[{'when':f'x{m}','model':ref(f'cartel{i}_x{m}')} for m in MULT],'fallback':{'type':'minecraft:empty'}} for i in range(N)]
escribir(f'{P}/items/ruleta_rueda.json',{'model':{'type':'minecraft:composite','models':[base]+carteles}})
escribir('resourcepack/pack.mcmeta',{'pack':{'description':'Casino: maquina y moneda','min_format':75,'max_format':104}})
print('ok',len(cab),len(pal))
