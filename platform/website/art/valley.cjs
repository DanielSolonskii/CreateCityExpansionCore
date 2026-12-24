// Offline scenery for the home page. Node + sharp; no runtime 3D dependency.
// One unit is one block. The mill wheel is projected separately by public/world.js.
const sharp = require('sharp');
const path = require('node:path');
const { max, min, floor, round, abs, sin, cos, sqrt, exp } = Math;
const clamp = v => min(1,max(0,v));
const mix = (a,b,f) => a + (b-a)*f;
let seed = 27078;
const random = () => (seed = Math.imul(seed,1664525)+1013904223 >>> 0) / 4294967296;
function noise(x,y,z) {
  let h = Math.imul(x,74569793) ^ Math.imul(y,19349663) ^ Math.imul(z,83492791);
  h = Math.imul(h ^ h>>>13, 1274126177);
  return ((h ^ h>>>16) >>> 0) / 4294967296;
}
const row=512, layer=row*320, base=256;
const map=new Uint8Array(layer*128);
const block=(x,y,z) => base+x+y*layer+z*row;
function box(x,y,z,w,h,d,m) {
  for(let k=z;k<z+d;k++) for(let j=y;j<y+h;j++) {
    const i=block(x,j,k);
    map.fill(m,i,i+w);
  }
}
const sea=11;
const [rock,earth,grass,fern,leaf,log,oak,wood,plaster,brick,copper,red,lamp,stone,slate,flower,glass,hay,white,sand,cedar,blue] =
  Array.from({length:22},(_,i)=>i+1);
const colors=[0,0x716574,0x81503c,0x81a343,0x375737,0x729432,0x42272a,0xad602c,0x633628,
  0xf2d8a9,0xbd5131,0x317779,0xab3624,0xffc253,0xb1a299,0x373047,0xff8551,0xffa331,
  0xe2a238,0xffe7c2,0xa57855,0x46652c,0x326371].map(n=>[n>>16,n>>8&255,n&255]);
function spruce(x,y,z,h) {
  box(x,y,z,1,h,1,log);
  for(let j=3;j<=h+1;j++) {
    const r=round((h+1-j)*.27+(j%3===0?1:0));
    for(let dx=-r;dx<=r;dx++) for(let dz=-r;dz<=r;dz++) {
      if(abs(dx)+abs(dz)>r*1.44+.7 || random()<.09)continue;
      if(dx||dz||j>=h)map[block(x+dx,y+j,z+dz)]=j>h-4?cedar:fern;
    }
  }
}
function tree(x,y,z,h) {
  box(x,y,z,1,h,1,wood);
  for(let i=0;i<7;i++) {
    const a=round(random()*6-3), b=round(random()*6-3);
    const c=h-round((abs(a)+abs(b))/2);
    box(x+a-2,y+c-1,z+b-2,5,2,5,i%3?leaf:cedar);
    box(x+a-1,y+c+1,z+b-1,3,1,3,leaf);
  }
}
function ground(x,z) {
  const river=3+8*sin(z*.055);
  const bank=max(0,abs(x-river)-13-3*sin(.2*z)-.06*z);
  const field=2.1*sin(x*.18+z*.1)+sin(z*.24)+sin(x*.37-z*.14);
  const hill=8*exp(-((x-21)**2+(z-56)**2)/245);
  const near=max(0,1-(z+abs(x)*.26)/29);
  const ridges=max(0,z-116)*(.17+.13*sin(x*.045+z*.035)+.12*sin(z*.083-x*.06)+.04*cos(x*.16));
  const gap=clamp((abs(x/z-.085)-.055)*3.9 + sin(z*.22+x*.07)*.26 + sin(x*.35)*.1);
  return max(sea-1,round(sea-2+min(8,bank*.59)+field*.63+hill+near*18+ridges*gap+bank*.08));
}
for(let z=2;z<309;z++)for(let x=-238;x<=238;x++){
  if(abs(x)>z*.85+15) continue;
  const y=ground(x,z);
  box(x,sea-1,z,1,y-sea+1,1,noise(x,y,z)>.1?rock:stone);
  box(x,y-2,z,1,2,1,earth);
  map[block(x,y,z)]=y>sea?grass:sand;
}
for(let z=16;z<280;z++)for(let x=-224;x<225;x++){
  if(abs(x)>z*.84+4)continue;
  const y=ground(x,z)+1;
  if(y<=sea+1 || (z<89 && x>5 && x<30 && z>32) || (z<62 && x>-24 && x<2 && z>27))continue;
  const p=random();
  if (p<.022 && z>30 && (z>50||x>18||x<0)) spruce(x,y,z,round(5+random()*10));
  else if(p<.033 && z>24)tree(x,y,z,round(4+random()*4));
  else if(p<.105)map[block(x,y,z)]=leaf;
  else if(p<.132)map[block(x,y,z)]=flower;
}
const lights=[];
function lantern(x,y,z) {
  map[block(x,y,z)]=lamp;
  lights.push([x+.5,y+.5,z+.5]);
}
function cottage(x,y,z,r,roof,tall=0) {
  const w=r*2+1, top=y+4+tall;
  box(x-r,sea-1,z,w,y-sea+1,w,rock);
  box(x-r,y,z,w,top-y,w,plaster);
  for(let a=-r;a<=r;a+=r) {
    box(x+a,y,z,1,top-y,1,wood);
    box(x-r,y,z+a+r,1,top-y,1,wood);
  }
  for(let a of [-r+1,1]){
    box(x+a,y+1,z,r-1,2,1,glass);
    box(x-r,y+1,z+r+a,1,2,r-1,glass);
  }
  box(x-r,top-1,z,w,1,w,wood);
  for(let i=0;i<=r+1;i++){
    const l=r+1-i;
    if(l)box(x-l+1,top+i,z,2*l-1,1,w,i===1?wood:oak);
    for(let side of [-l,l]){
      box(x+side,top+i,z-1,1,1,w+2,roof);
      box(x+side,top+i,z-2,1,1,1,log);
    }
  }
  box(x-1,top+1,z,2,2,1,glass);
  box(x+r-1,top+1,z+3,1,r+2,1,brick);
  box(x+r-1,top+r+3,z+3,1,1,1,log);
  lantern(x,top-2,z-1);
}
// Rooflines along both banks.
for(const side of [-1,1]) for(let j=0;j<14;j++){
  const x=side*(19+floor(random()*24)), z=74+j*5+round(random()*6);
  cottage(x,max(sea+2,ground(x,z)),z,3+round(random()),[blue,red,slate][j%3],round(random()*3));
}
for(let j=0;j<8;j++)cottage(-12-5*j,sea+2+j,49+j*3,4,j%2?blue:red,j%2);
cottage(29,sea+5,46,4,copper,1);
cottage(10,sea+2,68,3,red);
cottage(26,sea+7,60,5,blue,2);
cottage(5,sea+3,98,4,copper,2);
// Stone footbridge, plank deck, lanterns.
for(let x=-16;x<14;x++) {
  const arch=round(5*sqrt(max(0,1-((x+1)/9)**2)));
  box(x,sea+arch,60,1,6-arch,4,rock);
  box(x,sea+arch,60,1,1,1,stone);
  box(x,sea+6,60,1,1,4,wood);
  if(x%4===0)box(x,sea+7,60,1,1,1,log);
  if(x%8===0)lantern(x,sea+8,60);
}
// Mill: sandstone, dark oak beams, a gallery, two stepped roofs.
const mx=19, mz=51, foot=sea+8;
box(13,sea,49,13,8,15,rock);
box(13,foot-1,48,13,1,16,grass);
box(14,foot,50,11,6,11,stone);
box(15,foot+6,mz,9,8,9,plaster);
box(14,foot+5,50,11,1,11,wood);
for(let i=0;i<3;i++){
  const a=15+i*4;
  box(a,foot+6,mz,1,8,1,wood);
  box(15,foot+6,mz+4*i,1,8,1,wood);
  box(14+5*i,foot,50,1,5,1,wood);
  box(14,foot,50+5*i,1,5,1,wood);
}
for(let j of [6,10,13])box(15,foot+j,mz,9,1,9,wood);
for(let x of [17,21]){
  box(x,foot+7,mz,1,2,1,glass);
  box(15,foot+7,mz+x-15,1,2,1,glass);
}
box(18,foot,50,3,4,1,wood);
box(14,foot+1,52,1,2,2,glass);
for(let i=0;i<4;i++){
  box(15+i,foot+11+i,mz,1,1,1,wood);
  box(23-i,foot+11+i,mz,1,1,1,wood);
}
box(13,foot+5,49,13,1,13,log);
for(let i=0;i<13;i+=2){
  box(13+i,foot+6,49,1,1,1,oak);
  box(13,foot+6,49+i,1,1,1,oak);
}
for(let i=0;i<7;i++){
  const r=6-i;
  box(mx-r,foot+14+i,mz+4-r,2*r+1,1,2*r+1,i===0?log:i%2?brick:red);
}
box(mx,foot+20,55,1,3,1,log);
box(mx+1,foot+22,55,3,1,1,red);
box(mx,foot+11,48,1,1,4,log);
lantern(14,foot+7,49);
lantern(24,foot+7,49);
lantern(16,foot+3,49);
lantern(22,foot+3,49);
tree(17,ground(17,42)+1,42,5);
// Clear the view along the river.
for (let x=0;x<=10;x++)for(let z=25;z<49;z++){
  const y=ground(x,z);
  if(x<=7)box(x,max(sea,y+1),z,1,22,1,0);
}
box(13,foot+4,49,13,1,1,oak);
box(13,foot+4,50,1,1,12,oak);
box(17,foot+4,48,5,1,2,log);
box(18,foot+3,47,3,1,1,wood);
box(19,foot+2,47,1,1,1,lamp);
for(let i=0;i<5;i++)box(18,foot-1-i,47-i,3,1+i,1,stone);
for(let x=10;x<=13;x++)for(let z=42;z<49;z++){
  const h=ground(x,z);
  if(h>sea)box(x,h+1,z,1,1,1,random()>.5?hay:leaf);
}
box(24,foot+10,53,1,8,1,brick);
box(24,foot+18,53,1,1,1,log);
spruce(28,ground(28,42)+1,42,13);
spruce(33,ground(33,46)+1,46,16);
spruce(-31,ground(-31,44)+1,44,21);
spruce(-25,ground(-25,38)+1,38,15);
tree(-18,ground(-18,28)+1,28,9);
for(let x=-11;x<=11;x++) for(let z=9;z<25;z++){
  const y=ground(x,z);
  if(y<=sea)continue;
  if(random()<.14)map[block(x,y+1,z)]=flower;
}

// Traverse the block grid in camera space. Also used for reflected and shadow rays.
function trace(ox,oy,oz,dx,dy,dz,limit,shadow=false) {
  let x=floor(ox), y=floor(oy), z=floor(oz);
  const ax=abs(1/dx), ay=abs(1/dy), az=abs(1/dz);
  const sx=dx>0?1:-1, sy=dy>0?1:-1, sz=dz>0?1:-1;
  let tx=(sx>0?x+1-ox:ox-x)*ax, ty=(sy>0?y+1-oy:oy-y)*ay, tz=(sz>0?z+1-oz:oz-z)*az;
  let nx=0,ny=0,nz=0,d=0;
  while(y<122 && z<310 && z>=0 && y>=sea && x>-242 && x<242) {
    if(tx<ty && tx<tz){d=tx;tx+=ax;x+=sx;nx=-sx;ny=nz=0;}
    else if(ty<tz){d=ty;ty+=ay;y+=sy;ny=-sy;nx=nz=0;}
    else {d=tz;tz+=az;z+=sz;nz=-sz;nx=ny=0;}
    if(d>limit || y<sea)break;
    const m=map[block(x,y,z)];
    if(!m) continue;
    const u=ox+dx*d, v=oy+dy*d, w=oz+dz*d;
    if(m===flower) {
      if(shadow)continue;
      const a=round(((nx?w-z:u-x)-.5)*10),b=floor((v-y)*10);
      if(b>8 || (b>5?abs(a)>1:b>2?a!==0:abs(a)>2))continue;
      return {m:b>5?(x%2?white:flower):leaf,x,y,z,nx,ny,nz,u,v,w,d};
    }
    if((m===leaf||m===fern||m===cedar)&&noise(floor(u*8),floor(v*8),floor(w*8))<.115)continue;
    if(shadow)return true;
    return {m,x,y,z,nx,ny,nz,u,v,w,d};
  }
}
const sunX=.105,sunY=.113;
const warm=[255,180,119],cold=[139,153,210];
const night=process.argv.includes('--night');
function sky(a,b) {
  const x=a-sunX, y=b-sunY, r=sqrt(x*x+y*y);
  const t=clamp((b-.06)*2.9), k=clamp(1-r*1.9), high=clamp((b-.07)*4);
  let result=night?[34-t*23,55-t*39,104-t*58]:
    [mix(255,34,t),mix(173,115,t),mix(123,182,t)];
  if(!night) {
    const light=exp(-r*5.1);
    result[0]+=light*65;
    result[1]+=light*11;
    result[2]+=light*10;
    result[0]-=high*12;
    result[2]+=high*20;
  }
  if(max(abs(x),abs(y))<.032)return night?[208,237,255]:[335,303,226];
  const glow=exp(-r*14);
  for(let i=0;i<3;i++)result[i]+=glow*(night?58:25);
  if(night && noise(floor(a*550),floor(b*550),33)>.997)result=result.map(v=>v+105);
  // Fragments of cloud banks, projected on horizontal planes.
  if(b>.024)for(const h of [1,2]){
    const u=floor(a/b*7*h+4), v=floor(1/b*4*h+1);
    if(noise(floor(u/8),floor(v/3),h)*.7+noise(floor(u/3),floor(v/2),h)*.3<.68)continue;
    const shade=noise(floor(u/8),floor(v/4),h);
    const color=night?[52,67,111]:[255-high*56,167+shade*52-high*69,157+shade*22-high*9];
    return result.map((c,i)=>mix(c,color[i]+(night?0:22*k**4),.79*clamp((b-.015)*24)*clamp((r-.054)*12)));
  }
  return result;
}
function texture(hit) {
  const {m,x,y,z,nx,ny,u,v,w}=hit;
  const a=floor((nx?w-z:u-x)*16), b=floor((ny?w-z:v-y)*16);
  let color=colors[m];
  const n=noise(a,b,m), n2=noise(a>>1,b>>1,m);
  let f=.79+.20*noise(x,y,z)+n*.135+n2*.09;
  if(m===wood||m===log||m===oak) {
    f+=.12*noise(floor(a/5),b,1)-.09;
    if((m===oak?b%4===0:a%5===0))f-=.18;
  }
  if(m===grass) {
    if(!ny && b<12-n*3)color=colors[earth];
    else f+=.14*n2;
  }
  if(m===red||m===blue||m===slate||m===copper||m===brick||m===stone) {
    const s=m===stone?8:4;
    if(b%s===0 || ((a+((floor(b/s)%2)*s))%(2*s))===0)f-=.24;
    else f+=noise(floor(a/s),floor(b/s),m)*.09;
  }
  if(m===fern||m===leaf||m===cedar)f+=.5*n2+.15*n-.3;
  if(m===lamp||m===glass) {
    if(a<2||a>13||b<2||b>13||m===glass&&(a===7||b===8))return [86,45,24];
    return [325,161+80*n2+24*n,59+80*n2];
  }
  return color.map(c=>c*f);
}
function shade(hit,dx,dy) {
  const {m,x,y,z,nx,ny,nz,u,v,w,d}=hit;
  const rgb=texture(hit);
  const elev=clamp((v-sea)*.08);
  const lumen=m===lamp||m===glass;
  if(!lumen){
    // Contact shadows at neighbouring blocks.
    const front=block(x+nx,y+ny,z+nz);
    const edgeA=nx?row:1, edgeB=ny?row:layer;
    const a=nx?w-z:u-x,b=ny?w-z:v-y;
    const ao=(map[front-edgeA]?(1-a)**3:0)+(map[front+edgeA]?a**3:0)
       +(map[front-edgeB]?(1-b)**3:0)+(map[front+edgeB]?b**3:0);
    const occ=max(.36,1-.35*ao);
    const sun=night?0:max(0,-.76*nx+.58*ny-.32*nz);
    const lit=sun && !trace(u+nx*.002,v+ny*.002,w+nz*.002,-.76,.58,-.28,38,true);
    const bounce=occ*(ny>0?.91:nx?.74:.63)*(.68+.32*elev);
    let fire=0;
    if(z<132)for(const [lx,ly,lz] of lights){
      const rr=(u-lx)**2+(v-ly)**2+(w-lz)**2;
      if(rr<36)fire+=1.28/(1+rr);
    }
    const gold=fire+(lit?1.09*sun*occ:0);
    rgb[0]=rgb[0]*((night?.32:.79)*bounce+gold)+6;
    rgb[1]=rgb[1]*((night?.46:.84)*bounce+gold*.74)+5;
    rgb[2]=rgb[2]*((night?.88:1.13)*bounce+gold*.36)+15;
  }
  const fog=1-exp(-((max(0,d-28)/113)**1.43));
  const k=exp(-abs(dx-sunX)*4.6);
  const haze=night?[33,57,97]:[139+88*k,124+47*k,184-54*k];
  const rim=night?0:exp(-sqrt((dx-sunX)**2+(dy-sunY)**2)*8)*clamp((d-28)*.02);
  return rgb.map((c,i)=>mix(c,haze[i],fog)+rim*warm[i]*.24);
}
function ray(dx,dy) {
  const eye=sea+20.5;
  const depth=dy<0?(sea-eye)/dy:360;
  const hit=trace(0,eye,0,dx,dy,1,depth);
  if(hit)return shade(hit,dx,dy);
  if(depth>310)return sky(dx,dy);
  const x=dx*depth,z=depth;
  const ripple=noise(floor(x*1.4),floor(z*5),5)-.5;
  const wave=ripple*.069+.02*sin(z*5+.5*x);
  const ref=trace(x,sea+.001,z,dx+wave,-dy+wave,1,310);
  const color=ref?shade({...ref,d:ref.d+depth},dx,-dy):sky(dx,-dy*.56+wave);
  const water=night?[18,36,65]:[47,107,128];
  const glare=exp(-abs(dx+wave-sunX)*21)*max(0,.6+ripple)*clamp((z-22)*.025);
  return color.map((c,i)=>mix(water[i],c,.56+.13*ripple)+glare*(night?cold:warm)[i]);
}
async function render() {
  const width=Number(process.env.WIDTH||2160), height=round(width/1.6);
  const buf=Buffer.alloc(width*height*3);
  let ptr=0;
  const hot=[];
  for(let j=0;j<height;j++)for(let i=0;i<width;i++){
    const dx=((i+.5)/width-.5)*1.52,dy=(.5-(j+.5)/height)*.95-.045;
    const rgb=ray(dx,dy);
    if(rgb[0]>252&&rgb[1]>148&&rgb[2]<186)hot.push(ptr);
    for(let c=0;c<3;c++)buf[ptr++]=min(255,max(0,round(rgb[c])));
  }
  const raw={width,height,channels:3};
  const bloom=Buffer.alloc(buf.length);
  for(const p of hot){
    bloom[p]=255;
    bloom[p+1]=120;
    bloom[p+2]=55;
  }
  for(const sigma of [.004,.022]){
    const blur=await sharp(bloom,{raw}).blur(width*sigma).raw().toBuffer();
    for(let i=0;i<buf.length;i++)buf[i]=min(255,round(buf[i]+blur[i]*.28));
  }
  const name=night?'moonrise':'sunset';
  await sharp(buf,{raw}).jpeg({quality:90,chromaSubsampling:'4:4:4'}).toFile(
    path.join(process.env.OUT||path.join(__dirname,'../public/assets'),name+'.jpg'));
}
render();
