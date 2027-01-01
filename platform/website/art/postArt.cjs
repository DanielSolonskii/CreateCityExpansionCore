// Original miniature landscapes, deterministic 480 x 240 RGB, no fonts or external assets.
const fs = require('node:fs');
const path = require('node:path');
const { crc32, deflateSync } = require('node:zlib');
const w = 480, h = 240;
const image = new Uint32Array(w * h);
let seed;
const dice = n => Math.floor(((seed = Math.imul(1664525, seed) + 1013904223 >>> 0) / 4294967296) * n);
const mix = (a,b,t) => [0,8,16].reduce((c,k) => c | Math.round((a>>k&255)*(1-t)+(b>>k&255)*t)<<k,0);
function box(x,y,dx,dy,color) {
  const end = Math.min(w,Math.round(x+dx));
  const start = Math.max(0,Math.round(x));
  if (end <= start) return;
  for (let j=Math.max(0,Math.round(y));j<Math.min(h,Math.round(y+dy));j++) image.fill(color,j*w+start,j*w+end);
}
function beam(x,y,u,v,size,color) {
  const n = Math.ceil(Math.hypot(u-x,v-y)) || 1;
  for(let i=0;i<=n;i++) box(x+(u-x)*i/n,y+(v-y)*i/n,size,size,color);
}
function disc(x,y,r,color) {
  for(let i=-r;i<=r;i++) {
    const s = Math.round(Math.sqrt(r*r-i*i));
    box(x-s,y+i,2*s+1,1,color);
  }
}
function light(x,y,r,tint,t) {
  for(let j=Math.max(0,y-r);j<Math.min(y+r,h);j++) for(let i=Math.max(0,x-r);i<Math.min(w,x+r);i++) {
    const k=1-Math.hypot(i-x,j-y)/r;
    if(k>0) image[j*w+i]=mix(image[j*w+i],tint,t*k*k);
  }
}
function roof(cx,top,rx,height,lit,shade) {
  for(let j=0;j<height;j++) {
    const k=Math.round(j*rx/height);
    box(cx-k,top+j,k+1,1,lit);
    box(cx+1,top+j,k,1,shade);
  }
}
function fir(x,y,height,c) {
  box(x-1,y-height+6,3,height,c);
  for(let i=0;i<5;i++) roof(x,y-height+height*.14*i,height*(.07+.028*i),Math.round(height*.34),mix(c,0x80b896,.11),c);
}
function range(y,s,c,trees=true) {
  let noise=0;
  for(let i=0;i<w;i+=2) {
    noise=noise*.91+dice(5)-2;
    const j=y+noise+s*(Math.sin(i*.022+y)+.32*Math.cos(i*.049));
    box(i,j,2,h,c);
    if(trees && !dice(4)) fir(i,j+1,5+dice(14),c);
  }
}
function sky(top,horizon,x,y,night=false) {
  for(let i=0;i<h;i++) box(0,i,w,1,mix(top,horizon,Math.min(1,Math.floor(i/3)/48)));
  if(night) for(let i=0;i<230;i++) {
    const u=dice(w),v=dice(98);
    box(u,v,1,1,0xbfd9fb);
    if(i%19===0) {box(u-1,v,3,1,0xffffff);box(u,v-2,1,5,0xc3eeff);}
  }
  light(x,y,123,night?0x71bfff:0xffba57,.77);
  box(x-17,y-17,35,35,night?0xd4faff:0xfff9cd);
  light(x,y,61,0xfffdcc,.56);
  for(let i=0;i<22;i++) {
    const u=dice(w),v=9+dice(83),color=mix(image[v*w+u],0xffe6c6,night?.065:.37);
    for(let j=0;j<6;j++)box(u+dice(33)-18,v+dice(9),dice(52)+4,dice(5)+1,color);
  }
  if(!night)for(let i=0;i<8;i++){
    const u=x+24+dice(83),v=y-23+dice(32);
    beam(u,v,u+3,v+2,1,0x443746);beam(u+4,v+2,u+7,v,1,0x443746);
  }
}
function shore(y,c,tint) {
  box(0,y-6,w,6,0x24253a);
  box(0,y-6,w,1,tint);
  for(let j=y;j<h;j++) {
    for(let x=0;x<w;) {
      const n=2+dice(13),source=Math.max(0,Math.min(w-1,x+dice(10)-4));
      box(x,j,n,1,mix(c,image[(2*y-1-j)*w+source],.64-dice(28)/100));
      x+=n;
    }
    for(let i=0;i<6;i++) box(dice(w),j,2+dice(21),1,mix(c,tint,.1+dice(40)/100));
  }
}
function home(x,y,width,height,night=false,tower=false) {
  const color=night?[0x395374,0x70435b,0x415384]:[0xe9a35a,0xcd6644,0xf6d598,0xbb5c46];
  const shade=night?0x1e2043:0x553742, base=color[dice(color.length)];
  const u=x+Math.floor(width/2),top=y-height;
  box(x,top,width,height,base);box(u+5,top,width/2-5,height,mix(base,shade,.65));
  box(x,top,width,4,shade);
  for(let j=top+7;j<y-5;j+=12)for(let i=x+3;i<x+width-4;i+=7) {
    box(i,j,4,8,shade);
    if(dice(4))box(i,j+1,3,5,dice(3)?0xffdb82:0xf99157);
    box(i-1,j+7,6,1,mix(base,shade,.43));
  }
  const span=tower?42:Math.floor(width*.42);
  roof(u,top-span,Math.floor(width*.5)+5,span+1,night||tower?0x234d69:0xbb3e31,night?0x121c3a:0x5d3141);
  box(x-3,top,width+6,2,shade);
  if(tower) {
    box(u,top-span-12,2,17,0x252341);box(u+2,top-span-11,13,7,0xf24732);
    disc(u,top+14,11,shade);disc(u,top+14,9,0xffebaa);
    box(u-1,top+7,2,8,shade);beam(u,top+14,u+5,top+18,2,shade);
  }
}
function town(night) {
  sky(night?0x0d1e48:0x3987ad,night?0xe07176:0xffe3a9,night?132:107,65,night);
  range(106,17,night?0x3e4172:0x839d99);
  range(130,20,night?0x263459:0x446769);
  for(let i=0;i<24;i++) home(i*21-5,161,22,18+dice(28),night);
  for(let i=0;i<14;i++) home(i*36-14,183,36,32+dice(44),night);
  home(265,183,38,104,night,true);
  if(!night) {
    const c=0x342c3e;
    // The hoist above the unfinished timber frame.
    for(let j=54;j<166;j+=13) {
      beam(172,j,185,j+13,2,c);beam(185,j,172,j+13,2,c);
    }
    for(const x of [171,185])box(x,42,3,135,c);
    box(147,50,100,5,c);box(147,55,14,9,c);
    beam(148,50,178,29,2,c);beam(178,29,246,50,2,c);box(177,29,3,22,c);
    box(230,52,1,27,c);beam(230,78,218,87,1,c);beam(230,78,242,87,1,c);
    box(211,87,37,5,0x854333);box(211,87,37,1,0xffc777);
    for(let i=199;i<258;i+=14) box(i,106,3,73,0x512d31);
    for(let j=112;j<180;j+=13) box(195,j,66,4,0x7f3e29);
  }
  shore(186,night?0x161b47:0x236078,0xffcf73);
  for (let k=0;k<2;k++) {
    const x=k?352:77,y=k?209:197;
    box(x,y,31,3,0x241c32);box(x+3,y+3,24,3,0x241c32);
    box(x+12,y-31,1,32,0x2e2634);
    for(let j=1;j<25;j++)box(x+14,y-28+j,j*.6,1,night?0xf9aa59:0xffe2a8);
  }
  if(night){
    for(let i=0;i<19;i++) {
      const x=34+dice(409),y=13+dice(118);
      box(x,y,5,7,0xe85232);box(x+1,y+2,3,5,0xffcf68);light(x+2,y+5,22,0xff8a30,.65);
    }
    for(let i=0;i<w;i++) {
      const j=Math.round(51*Math.sin(i*Math.PI/w)-6);
      box(i,j,1,2,0x19152b);
      if(i%18===0){box(i-1,j+2,4,6,0xffd376);light(i,j+6,15,0xff972e,.64);}
    }
  }
}
function railway(){
  sky(0x22588a,0xffd694,300,63);
  for(const [x,y] of [[-8,43],[85,26],[386,52],[471,21],[172,71]]) {
    roof(x,y,138,130,0x93aeb9,0x567492);roof(x,y,36,34,0xfff3d9,0xc1dbdf);
  }
  range(125,14,0x33536c);range(154,13,0x254556);
  shore(192,0x285365,0xffe29b);
  for(let i=0;i<9;i++){
    const x=i*63;
    box(x,143,16,50,0x292639);box(x,143,4,50,0xb96c47);
    for(let j=0;j<22;j++){
      box(x+16,147+j,22-j,1,0x302a37);box(x+41+j,147+j,22-j,1,0x302a37);
    }
    box(x,147,18,4,0x65404a);
  }
  box(0,135,w,13,0x211e31);box(0,139,w,3,0xf08a44);
  for(let x=25;x<278;x+=64){
    box(x,111,62,22,0xb83229);box(x-1,109,64,4,0x302736);
    for(let i=0;i<7;i++)box(x+i*8+4,115,6,8,0xffe791);
    box(x,125,62,3,0xffac41);box(x+4,132,54,4,0x201e2c);
  }
  box(279,100,30,31,0xb13327);box(276,97,36,5,0x212232);
  box(283,104,19,12,0xffcf6e);box(291,104,2,12,0x5b3437);
  box(308,108,52,21,0x192132);box(310,109,48,3,0x637485);
  box(339,92,12,16,0x232136);box(336,88,18,5,0x202235);
  box(281,126,83,4,0xe24b2e);box(360,115,6,7,0xffee8e);
  for(let i=0;i<6;i++){disc(287+i*13,132,6,0x1b1b2b);disc(287+i*13,132,3,0xaa5240);}
  beam(312,132,350,132,2,0xf4ac69);
  for(let i=0;i<118;i++){
    const t=i/118,x=340-163*t,y=82-49*Math.sqrt(t)+7*Math.cos(t*9);
    box(x-dice(19),y-dice(13),dice(19)+2,dice(13)+5,mix(0xfff8dd,0xe2dbd1,t));
  }
  light(364,119,38,0xffcc48,.69);
}
function works(){
  sky(0x442f58,0xff903e,174,86);
  range(119,28,0x905060,false);range(145,23,0x50324a,false);
  for(let i=0;i<25;i++)box(i*21,126+dice(27),24,54,0x462737);
  for(const [x,y] of [[96,75],[242,53],[279,77],[371,44]]) {
    for(let i=0;i<72;i++){
      const t=i/72;box(x-t*104-dice(7),y-13-27*Math.sqrt(t)+dice(10),dice(23)+8,6+dice(8),mix(0x54425c,0xa86460,t));
    }
    box(x,y,17,128,0x713540);box(x+11,y,6,128,0x311e34);
    for(let j=0;j<3;j++) box(x,y+j*17+2,17,7,0xe3ae7e);
    box(x-2,y-2,21,5,0x271829);
  }
  for(const [x,y] of [[130,98],[339,105],[160,128],[55,119]]) {
    box(x,y,8,64,0x36223b);box(x,y,86,8,0x36223b);
    box(x+1,y,86,2,0xffb354);box(x+82,y,8,79,0x402537);
    for(let i=0;i<5;i++)box(x+i*18,y-2,3,12,0x743746);
  }
  for(const x of [30,107,184,261,338,415]){
    const y=114+dice(32);
    box(x,y,78,80,0x462334);
    for(let i=0;i<74;i++)box(x+i,y-i*.31,1,i*.31+1,0x331e32);
    beam(x,y,x+74,y-23,2,0xffa653);
    for(let j=y+6;j<183;j+=19) for(let i=0;i<7;i++){
      box(x+i*10+5,j,7,13,0xd94728);box(x+i*10+5,j+4,7,8,0xffb63e);
      box(x+i*10+8,j,1,13,0x672538);
    }
  }
  shore(187,0x281d3a,0xff8d42);light(252,160,103,0xff6023,.43);
  // A pair of meshing wheels on the quay.
  for(const [x,y,r] of [[327,152,36],[381,174,19]]) {
    const ink=0x201b2d;
    for(let j=0;j<360;j++){
      const a=j*Math.PI/180;
      for(let d=r-5;d<=r+(j%24<11?4:0);d++)box(x+d*Math.cos(a),y+d*Math.sin(a),2,2,ink);
      if(!(j%60))beam(x,y,x+r*Math.cos(a),y+r*Math.sin(a),3,ink);
    }
    disc(x,y,8,ink);disc(x,y,3,0xab5532);
  }
}
function int(n){const data=Buffer.alloc(4);data.writeUInt32BE(n);return data;}
function chunk(name,data){
  const body=Buffer.concat([Buffer.from(name),data]);
  return Buffer.concat([int(data.length),body,int(crc32(body))]);
}
for(const [id,draw] of Object.entries({build:()=>town(false),rail:railway,industry:works,community:()=>town(true)})){
  seed=271+id.length;
  draw();
  for(const x of [0,13,32,49,71,417,441,459,478])fir(x,245,47+dice(108),0x11192a);
  for(const x of [5,31,62,82,402,443,471])fir(x,258,37+dice(63),0x0f1422);
  const bytes=Buffer.alloc((3*w+1)*h);
  image.forEach((v,i)=>bytes.writeUIntBE(v,1+3*i+Math.floor(i/w),3));
  fs.writeFileSync(path.join(__dirname,'../public/assets/post-'+id+'.png'),Buffer.concat([
    Buffer.from('89504e470d0a1a0a','hex'),chunk('IHDR',Buffer.concat([int(w),int(h),Buffer.from([8,2,0,0,0])])),
    chunk('IDAT',deflateSync(bytes)),chunk('IEND',Buffer.alloc(0))
  ]));
}
