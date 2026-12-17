// Original 32px travelling companion collection. Run with Node 24.
import {mkdirSync,writeFileSync} from 'node:fs';
import {deflateSync,crc32} from 'node:zlib';
const root='src/wardrobe/assets/erethon/';
function save(path,data){
    mkdirSync(root+path.slice(0,path.lastIndexOf('/')),{recursive:true});
    writeFileSync(root+path,Buffer.isBuffer(data)?data:JSON.stringify(data));
}
function word(n){const b=Buffer.alloc(4);b.writeUInt32BE(n);return b}
function chunk(type,bytes){
    const data=Buffer.concat([Buffer.from(type),bytes]);
    return Buffer.concat([word(bytes.length),data,word(crc32(data))]);
}
const frames=12;
function draw(id,palette,shape){
    const colors=['151426','513044','b36942','ffce73',...palette,'ffface'];
    const map=new Map();
    function line(x,y,u,v,c,r=0){
        const n=Math.max(Math.abs(x-u),Math.abs(y-v),1);
        for(let i=0;i<=n;i++) for(let a=-r;a<=r;a++) for(let b=-r;b<=r;b++){
            if(a*a+b*b<=r*r)map.set(Math.round(x+(u-x)*i/n)+a+32*(Math.round(y+(v-y)*i/n)+b),c);
        }
    }
    // Shared bronze grip and inset stone
    line(3,28,12,19,1,1);
    line(3,27,10,20,2);
    for(let i=4;i<10;i+=2)line(i,30-i,i+1,31-i,3);
    line(3,28,3,28,3,2);
    line(3,28,3,28,6,1);
    shape(line);
    const raw=[];
    for(let f=0;f<frames;f++)for(let y=0;y<32;y++){
        raw.push(0);
        for(let x=0;x<32;x++){
            const k=x+32*y;
            let c=map.get(k);
            if(c===undefined && [1,-1,32,-32].some(d=>map.has(k+d))) c=0;
            if(c===undefined){raw.push(0,0,0,0);continue}
            if(c>=5 && c<7 && Math.abs(x-y+9-f*4)<3)c++;
            raw.push(...Buffer.from(colors[c],'hex'),255);
        }
    }
    const key='item/wardrobe/'+id;
    save('textures/'+key+'.png',Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),
        chunk('IHDR',Buffer.concat([word(32),word(32*frames),Buffer.from([8,6,0,0,0])])),
        chunk('IDAT',deflateSync(Buffer.from(raw))),chunk('IEND',Buffer.alloc(0))]));
    save('textures/'+key+'.png.mcmeta',{animation:{frametime:4,interpolate:true}});
    save('models/'+key+'.json',{parent:'minecraft:item/handheld',textures:{layer0:'erethon:'+key}});
    save('items/wardrobe/'+id+'.json',{model:{type:'minecraft:model',model:'erethon:'+key}});
}
draw('lanternsong',['154456','259a94','96ffe1'],l=>{
    l(12,19,26,5,4,3);
    l(26,5,30,1,5);
    l(12,17,28,3,5,1);
    l(11,17,25,3,6);
    l(13,20,29,4,6);
    l(15,16,25,6,3);
    l(6,15,16,25,2,1);
    l(6,14,17,25,3);
    l(6,15,7,10,3);l(16,25,21,24,3);
    l(11,20,11,20,4,2);l(11,20,11,20,6,1);
});
draw('veilfeather',['41285e','9951c4','ff94ab'],l=>{
    l(11,20,23,8,4,2);
    for(let i=0;i<4;i++){
        const x=12+i*4,y=16-i*4;
        l(x,y,x+5,y-3,5,1);
        l(x,y-1,x+5,y-4,6);
    }
    l(13,20,26,7,6);
    l(7,15,15,23,3,1);
    l(7,14,11,15,3);l(15,24,21,20,5,1);l(16,23,22,19,6);
    l(10,21,10,21,4,2);l(10,21,10,21,6,1);
});
draw('shardfall',['332e59','6066b2','69f6ff'],l=>{
    l(9,22,24,7,2,1);l(10,22,24,8,3);
    l(16,6,26,16,4,3);
    for(let i=0;i<4;i++){
        const x=14+i*4,y=4+i*4;
        l(x+3,y,x-1,y+5,5,2);
        l(x+3,y,x-2,y+5,6);
        l(x-1,y+5,x-3,y+5,3);
    }
    l(14,12,20,18,3,1);
    l(20,11,20,11,4,3);l(20,11,20,11,6,2);l(19,10,20,11,7);
});
