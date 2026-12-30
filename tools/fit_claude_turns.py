"""Find where the pack's front hair, face, eyes and brows are in each drawn view: three-quarter left and right, and looking up.

usage: python tools/fit_claude_turns.py <original pack dir> <fit dir>
Writes fit_<side>.npz (offsets in pixels of the drawing) and fit_<side>.png (drawing, refitted parts, difference).
"""
import json,sys,subprocess,numpy as np,torch,time
from pathlib import Path
import torch.nn.functional as F
from PIL import Image,ImageDraw
from scipy.interpolate import RBFInterpolator
from scipy import ndimage as nd
torch.set_num_threads(4)
PACK,W=sys.argv[1:3]
if len(sys.argv)<4:
    Path(W).mkdir(parents=True,exist_ok=True)
    for k in('far','near','up'): subprocess.run([sys.executable,__file__,PACK,W,k],check=True)  # near starts from far's points
    sys.exit()
side=sys.argv[3]; PIC='claude-look-up' if side=='up' else f'claude-34-flower-{side}'; RISE=40 if side=='up' else 0; D=Path(__file__).resolve().parent.parent/'docs/live2d/custom-claude'; S,TX,TY=1.7018243,-1038.588,-462.408
X0,Y0,X1,Y1=150,80,770,720; H,Wd=Y1-Y0,X1-X0
rig=json.load(open(PACK+"/rig.json",encoding="utf-8")); P={p["id"]:p for p in rig["parts"]}
def layer(i):
    b=P[i]["bounds"]; im=Image.open(f"{PACK}/{P[i]['src']}").convert("RGBA"); a=np.asarray(im).astype(np.float32)/255; a[...,:3]*=a[...,3:]
    t=torch.tensor(a).permute(2,0,1)[None]; yy,xx=torch.meshgrid(torch.arange(H)+Y0+.5,torch.arange(Wd)+X0+.5,indexing="ij")
    u=((xx-TX)/S-b["x"])/b["w"]*2-1; v=((yy-TY)/S-b["y"])/b["h"]*2-1
    k=max(1,round(im.size[0]/(b["w"]*S))); t=F.avg_pool2d(t,k) if k>1 else t
    return F.grid_sample(t,torch.stack([u,v],-1)[None],align_corners=False)[0]*P[i].get("opacity",1)
def over(ids):
    o=torch.zeros(4,H,Wd)
    for i in ids: l=layer(i); o=l+o*(1-l[3:])
    return o
T=torch.tensor(np.asarray(Image.open(f"{D}/{PIC}.png").convert("RGB"))[Y0:Y1,X0:X1].astype(np.float32)/255).permute(2,0,1)
r,g,b=T; sat=(r-b)/r.clamp(min=.01); hairT=((sat>.42)&(r>.28)).float()
skin=((r>.8)&(g>.65)&(sat<.35)&(r-b>.02)).numpy(); lab,_=nd.label(nd.binary_opening(skin)); 
sx,sy=dict(near=(420,560),far=(500,580),up=(433,520))[side]; faceT=torch.tensor(lab==lab[sy-Y0,sx-X0]).float()
yy,xx=torch.meshgrid(torch.arange(H)+Y0+.5,torch.arange(Wd)+X0+.5,indexing="ij")
blur=lambda t,s:t if s<.5 else (lambda k:F.conv2d(F.conv2d(t[:,None],k[None,None,None],padding=(0,len(k)//2)),k[None,None,:,None],padding=(len(k)//2,0))[:,0])((lambda q:q/q.sum())(torch.exp(-(torch.arange(-int(3*s),int(3*s)+1).float()/s)**2/2)))
def fit(src,a,bb,want,seen,cells=(14,14),steps=(8,4,2,1),smooth=3.,iters=70):
    """a: points on the part, bb: the same points in the drawing. Backward field: rbf start + bicubic correction."""
    a,bb=np.array(a,float),np.array(bb,float); cov=np.where((want.numpy()>0)|(src[3].numpy()>.1))
    q=np.stack([xx.numpy()[::8,::8].ravel(),yy.numpy()[::8,::8].ravel()],1)
    d=RBFInterpolator(bb,a-bb,kernel="thin_plate_spline",smoothing=5,degree=1)(q).reshape(xx[::8,::8].shape+(2,))
    d0=F.interpolate(torch.tensor(d).float().permute(2,0,1)[None],size=(H,Wd),mode="bicubic",align_corners=True)[0]
    c=torch.zeros(1,2,*cells,requires_grad=True); opt=torch.optim.Adam([c],lr=.6)
    for s in steps:
        sb,Tb=blur(src,s),blur(T,s)
        for _ in range(iters):
            f=d0+F.interpolate(c,size=(H,Wd),mode="bicubic",align_corners=True)[0]
            uv=torch.stack([(xx+f[0]-X0)/Wd*2-1,(yy+f[1]-Y0)/H*2-1],-1)[None]
            w=F.grid_sample(sb[None],uv,align_corners=False)[0]
            # shown part must look like the drawing where it can be seen, and must cover all it should
            loss=(seen*(w[:3]-w[3:]*Tb).abs().sum(0)).sum()/seen.sum()+1.2*(want*(1-w[3]).clamp(min=0)).sum()/want.sum().clamp(min=1)
            e=c[0]; bend=(e[:,2:]-2*e[:,1:-1]+e[:,:-2]).pow(2).mean()+(e[:,:,2:]-2*e[:,:,1:-1]+e[:,:,:-2]).pow(2).mean()
            (loss+smooth*1e-3*bend).backward(); opt.step(); opt.zero_grad()
    f=(d0+F.interpolate(c,size=(H,Wd),mode="bicubic",align_corners=True)[0]).detach()
    # invert: where does each part point go
    g=torch.zeros(2,H,Wd)
    for _ in range(40):
        uv=torch.stack([(xx+g[0]-X0)/Wd*2-1,(yy+g[1]-Y0)/H*2-1],-1)[None]; g=.5*g-.5*F.grid_sample(f[None],uv,align_corners=False,padding_mode="border")[0]
    return f,g,float(loss.detach())
L=dict(far=dict(
 hair=([(433,113),(427,173),(391,160),(457,162),(335,200),(300,250),(275,310),(261,400),(263,470),(341,342),(498,325),(379,475),(417,500),(454,505),(464,477),(363,405),(478,400),(318,583),(326,653),(290,660),(542,574),(542,601),(588,440),(540,250),(570,330),(585,420),(240,240),(200,310),(183,380),(187,470),(300,165),(640,350),(640,450),(600,165)],
       [(448,110),(508,175),(474,161),(533,164),(425,200),(390,260),(375,310),(358,400),(362,470),(450,340),(593,330),(490,475),(524,500),(558,507),(564,477),(476,405),(578,400),(417,585),(412,652),(370,658),(616,575),(616,604),(660,452),(630,250),(650,330),(660,420),(330,230),(293,310),(275,380),(268,470),(380,155),(700,350),(712,450),(620,180)]),
 face=([(433,684),(565,600),(301,600),(433,560),(510,650),(356,650),(300,430),(570,430)],[(522,683),(623,600),(380,600),(552,560),(580,650),(425,650),(385,430),(640,430)]),
 eye_R=([(255,474),(340,488),(385,478),(340,442),(335,523)],[(353,474),(433,488),(483,478),(435,442),(430,523)]),
 eye_L=([(486,478),(527,488),(612,474),(535,440),(535,523)],[(574,478),(600,488),(668,474),(612,442),(612,523)]),
 brow_R=([(263,422),(330,398),(372,404)],[(362,419),(440,398),(486,406)]), brow_L=([(480,404),(530,396),(592,418)],[(585,401),(612,397),(655,415)])),
near=dict(
 face=([(433,684),(565,600),(301,600),(433,560),(510,650),(356,650),(300,430),(570,430)],[(386,686),(520,600),(281,600),(360,560),(455,650),(325,650),(268,430),(520,430)]),
 eye_R=([(255,474),(340,488),(385,478),(340,442),(335,523)],[(236,474),(301,488),(364,478),(298,444),(300,523)]),
 eye_L=([(486,478),(527,488),(612,474),(535,440),(535,523)],[(430,478),(473,488),(556,474),(480,442),(480,523)]),
 brow_R=([(263,422),(330,398),(372,404)],[(243,412),(280,402),(325,404)]), brow_L=([(480,404),(530,396),(592,418)],[(430,404),(480,398),(540,416)])),
up=dict(
 face=([(433,684),(565,600),(301,600),(300,430),(570,430)],[(433,679),(568,596),(301,596),(300,425),(570,425)]),
 eye_R=([(255,474),(340,488),(385,478),(340,442),(335,523)],[(255,445),(339,449),(383,436),(340,402),(333,480)]),
 eye_L=([(486,478),(527,488),(612,474),(535,440),(535,523)],[(484,436),(525,447),(611,444),(530,400),(537,480)]),
 brow_R=([(263,422),(330,398),(372,404)],[(273,380),(330,352),(369,354)]), brow_L=([(480,404),(530,396),(592,418)],[(483,353),(515,348),(580,375)])))[side]
if side=="up":
    a,_=json.load(open(W+"/hairfar.json")); L["hair"]=(a,[(x,float(np.interp(y,[113,173,333,440,505,583,653],[113,150,296,405,453,548,617]))) for x,y in a])
elif side=="near":
    a,bb=json.load(open(W+"/hairfar.json")); m=lambda p:(866-p[0],p[1]); L["hair"]=([m(p) for p in a],[(866-p[0]-(q[0]-p[0])*.56,p[1]+(q[1]-p[1])*.56) for p,q in zip(a,bb)])
else: json.dump(L["hair"],open(W+"/hairfar.json","w"))
out={}; t0=time.time()
hair=over(["hair_bangs"])
lash=torch.zeros(H,Wd)
for k in("eye_R","eye_L"):
    b2=np.array(L[k][1]); x0,x1=b2[:,0].min()-8,b2[:,0].max()+8; lash[(xx>x0)&(xx<x1)&(yy>436-RISE)&(yy<532-RISE)]=1
want=hairT*((yy>150)&(yy<505-RISE*1.3)&(xx>(330 if side=="far" else 250))&(xx<(640 if side=="far" else 545))).float()*(1-lash)
orn=((xx>(712 if side=="far" else 566))&(yy>185)).float()
f,out["hair"],l=fit(hair,*L["hair"],want,(1-lash)*(1-orn)+1e-6); print(side,"hair loss",round(l,4),round(time.time()-t0)); Wh=f
seen=(faceT>0).float(); seen=torch.maximum(seen,torch.tensor(nd.binary_dilation(faceT.numpy()>0,iterations=5)).float()*(1-hairT))*(1-lash)
f,out["face"],l=fit(over(["face_base"]),*L["face"],faceT,seen+1e-6,cells=(7,7),smooth=20); print("face",round(l,4),round(time.time()-t0)); Wf=f
W_={}
for k in("R","L"):
    ids=[i for i in P if i.startswith(f"eye_{k}_") and not i.endswith(("closed","starry","front","soft","rim"))]; b2=np.array(L["eye_"+k][1])
    box=((xx>b2[:,0].min()-14)&(xx<b2[:,0].max()+14)&(yy>434-RISE)&(yy<534-RISE)).float()
    W_[k],out["eye_"+k],l=fit(over(ids),*L["eye_"+k],torch.zeros(H,Wd),box,cells=(9,9),steps=(4,2,1),smooth=30); print("eye",k,round(l,4),round(time.time()-t0))
    f,out["brow_"+k],l=fit(over(["brow_"+k]),*L["brow_"+k],torch.zeros(H,Wd),((yy>385-RISE*1.2)&(yy<432-RISE)).float(),cells=(5,5),steps=(3,1.5),smooth=60); W_["b"+k]=f
np.savez(f"{W}/fit_{side}.npz",**{k:v.numpy() for k,v in out.items()})
wr=lambda s,f:F.grid_sample(s[None],torch.stack([(xx+f[0]-X0)/Wd*2-1,(yy+f[1]-Y0)/H*2-1],-1)[None],align_corners=False)[0]
o=torch.ones(3,H,Wd)*torch.tensor([.35,.55,.78])[:,None,None]
for s,f in((over(["face_base"]),Wf),*[(over([i for i in P if i.startswith(f"eye_{k}_") and not i.endswith(("closed","starry","front","soft","rim"))]),W_[k]) for k in"RL"],*[(over(["brow_"+k]),W_["b"+k]) for k in"RL"],(hair,Wh)): w=wr(s,f); o=w[:3]+o*(1-w[3:])
Image.fromarray((torch.cat([T,o,(o-T).abs()],2).clamp(0,1).permute(1,2,0).numpy()*255).astype(np.uint8)).save(f"{W}/fit_{side}.png")
