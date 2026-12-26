"""Tạo toàn bộ âm thanh của game bằng toán (không dùng file của ai). Chạy: python sounds.py"""
import numpy as np, wave, subprocess, os, imageio_ffmpeg
SR=44100; rng=np.random.default_rng(5); OUT='../app/src/main/res/raw/'
def T(s): return np.arange(int(SR*s))/SR
def lp(x,fc):
    X=np.fft.rfft(x); f=np.fft.rfftfreq(len(x),1/SR); return np.fft.irfft(X/(1+(f/fc)**4),len(x))
def bp(x,a,b):
    X=np.fft.rfft(x); f=np.fft.rfftfreq(len(x),1/SR); return np.fft.irfft(X*np.exp(-((np.log(f+1)-np.log((a*b)**.5))/np.log(b/a))**2*3),len(x))
def verb(x,sec,mix,wrap=False):
    n=int(SR*sec); ir=np.stack([rng.standard_normal(n)*np.exp(-np.arange(n)/SR*5.5/sec) for _ in range(2)]); ir=np.stack([lp(i,3800) for i in ir]); ir/=np.sqrt((ir**2).sum(1,keepdims=True))
    m=len(x[0]) if wrap else len(x[0])+n
    out=[]
    for c in range(2):
        L=m if wrap else 2**int(np.ceil(np.log2(m)))
        w=np.fft.irfft(np.fft.rfft(x[c],L)*np.fft.rfft(ir[c],L),L)[:m]; d=np.zeros(m); d[:len(x[c])]=x[c]; out.append(d*(1-mix)+w*mix)
    return np.stack(out)
def save(name,x,peak):
    x=x/np.abs(x).max()*peak; w=wave.open(name+'.wav','wb'); w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes((x.T*32767).astype('<i2').tobytes()); w.close()
    subprocess.run([imageio_ffmpeg.get_ffmpeg_exe(),'-y','-loglevel','error','-i',name+'.wav','-c:a','libvorbis','-q:a','4',OUT+name+'.ogg'],check=True); os.remove(name+'.wav')
def bell(f,s,dec):
    t=T(s); return sum(a*np.sin(2*np.pi*f*r*t+p)*np.exp(-t*dec*(1+.7*i)) for i,(r,a,p) in enumerate([(1,1,0),(2.0,.35,1),(2.76,.28,2),(5.4,.12,.4)]))
# Nền biển sâu 48 giây, lặp liền mạch: mọi thành phần có chu kỳ nguyên trong vòng lặp
D=48; t=T(D); x=np.zeros((2,len(t)))
def loopf(f): return round(f*D)/D
chords=[[73.42,110,164.81,220,329.63],[65.41,98,146.83,246.94,293.66],[87.31,130.81,174.61,220,329.63],[73.42,110,146.83,261.63,349.23]]
for i,ch in enumerate(chords):
    c=(i+.5)*D/4; d=np.abs((t-c+D/2)%D-D/2); g=np.clip(1-(d-3.2)/5.6,0,1); g=g*g*(3-2*g)
    for k,f in enumerate(ch):
        for s in (-1,1):
            ff=loopf(f*(1+s*.0016)); v=(np.sin(2*np.pi*ff*t+rng.random()*6)+.22*np.sin(2*np.pi*2*ff*t)+.08*np.sin(2*np.pi*3*ff*t))*g*(1+.35*np.sin(2*np.pi*round(D*(.09+.03*k))/D*t+k))*(.9/(1+k*.35))
            x[0]+=v*(.75+.25*s); x[1]+=v*(.75-.25*s)
nz=lp(rng.standard_normal(len(t)),260)*22; sw=.55+.45*np.sin(2*np.pi*4/D*t)
x+=nz*sw*.55
for _ in range(15):
    f=rng.choice([587.33,659.26,880,987.77,1174.66,1318.5]); at=int(rng.random()*len(t)); b=bell(f,3.5,1.7)*.20; p=rng.random(); ix=(at+np.arange(len(b)))%len(t); x[0,ix]+=b*(1-p); x[1,ix]+=b*p
for _ in range(16):
    n=T(.09+.08*rng.random()); f=280+rng.random()*420; b=np.sin(2*np.pi*(f*n+f*3.2*n*n))*np.sin(np.pi*n/n[-1])*.22; at=int(rng.random()*len(t)); ix=(at+np.arange(len(b)))%len(t); x[:,ix]+=b
save('deep',verb(x,4.5,.5,True),.5)
# Vỏ nứt
c=np.zeros(int(SR*.5))
for _ in range(26):
    at=int(abs(rng.normal(0,.055))*SR); g=T(.018); k=bp(rng.standard_normal(len(g)),1500,6500)*np.exp(-g*330)*rng.uniform(.3,1); c[at:at+len(k)]+=k
th=T(.18); c[:len(th)]+=np.sin(2*np.pi*(150*th-210*th*th))*np.exp(-th*26)*.6*np.abs(c).max()
save('crack',verb(np.stack([c,np.roll(c,60)]),1.1,.28),.8)
# Gom năng lượng
s=T(2.05); u=s/s[-1]; ph=2*np.pi*np.cumsum(110*2**(u*u*2.6))/SR
c=(np.sin(ph)+.5*np.sin(ph*1.5)+.3*np.sin(ph*2.01))*u**1.8*(1-.4*np.sin(2*np.pi*(4*s+3.4*s*s))**2)+bp(rng.standard_normal(len(s)),900,5200)*u**3*2.4
c*=np.clip((s[-1]-s)/.03,0,1); save('charge',verb(np.stack([c,np.roll(c,300)]),1.0,.3),.55)
# Nở
n=T(3.4); x=np.zeros((2,len(n))); b=np.sin(2*np.pi*(46*n+38*(1-np.exp(-n*9))/9*2.4))*np.exp(-n*3.6)*1.5; x+=b
w=bp(rng.standard_normal(len(n)),500,7000)*np.exp(-n*5.5)*3.2; x+=np.stack([w,np.roll(w,900)])
for i,f in enumerate([293.66,440,587.33,659.26,880,1174.66,1318.51,1760]):
    k=bell(f,2.6,1.5)*.34; at=int(SR*(.05+.062*i)); m=min(len(k),len(n)-at); p=.5+.4*np.sin(i*2.1); x[0,at:at+m]+=k[:m]*(1-p); x[1,at:at+m]+=k[:m]*p
save('hatch',verb(x,2.8,.42),.92)
# Chạm: bong bóng
p=T(.13); c=np.sin(2*np.pi*(330*p+1500*p*p))*np.exp(-p*24)*np.clip(p/.004,0,1); save('pop',verb(np.stack([c,c]),.6,.25),.6)
