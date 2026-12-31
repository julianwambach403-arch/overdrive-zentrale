// Ersetzt im Android-WebView, was dort fehlt: Web Bluetooth, Sprachausgabe, Speichern, Kopieren. Gegenstück: MainActivity.Bridge
(()=>{const N=window.ODNative;if(!N)return;
window.WEB_URL='https://julianwambach403-arch.github.io/overdrive-zentrale/';
let no=0;const wait=new Map(),devs=new Map();
const call=(ms,f)=>new Promise((ok,err)=>{const id=++no,t=ms&&setTimeout(()=>{wait.delete(id);err(new DOMException('Zeit abgelaufen','NetworkError'))},ms);wait.set(id,(good,v)=>{clearTimeout(t);good?ok(v):err(new DOMException(v||'Fehler',v=='abgebrochen'?'NotFoundError':'NetworkError'))});f(id)});
window.__odDone=(id,ok,v)=>{const f=wait.get(id);if(f){wait.delete(id);f(ok,v)}};
window.__odData=(a,hex)=>{const c=devs.get(a)?.rx;if(!c)return;c.value=new DataView(Uint8Array.from(hex.match(/../g)||[],h=>parseInt(h,16)).buffer);c.dispatchEvent(new Event('characteristicvaluechanged'))};
window.__odGone=a=>{const d=devs.get(a);if(d&&d.gatt.connected){d.gatt.connected=false;d.dispatchEvent(new Event('gattserverdisconnected'))}};
const bytes=b=>b instanceof ArrayBuffer?new Uint8Array(b):new Uint8Array(b.buffer,b.byteOffset,b.byteLength);
class Char extends EventTarget{constructor(d,u){super();this.d=d;this.uuid=u;this.value=null}
 writeValueWithoutResponse(b){const h=Array.from(bytes(b),x=>x.toString(16).padStart(2,'0')).join('');return call(1500,id=>N.write(this.d.id,h,id))}
 async startNotifications(){this.d.rx=this;await call(5000,id=>N.subscribe(this.d.id,id));return this}}
class Dev extends EventTarget{constructor(id,name){super();this.id=id;this.name=name;const d=this;this.gatt={device:d,connected:false,
 async connect(){await call(25000,i=>N.connect(d.id,i));this.connected=true;return this},
 disconnect(){N.disconnect(d.id);window.__odGone(d.id)},
 async getPrimaryService(){return{getCharacteristic:async u=>new Char(d,u)}}}}}
Object.defineProperty(navigator,'bluetooth',{configurable:true,value:{requestDevice:async()=>{const v=JSON.parse(await call(0,id=>N.scan(id)));let d=devs.get(v.id);if(!d)devs.set(v.id,d=new Dev(v.id,v.name));return d}}});
if(!window.speechSynthesis){window.SpeechSynthesisUtterance=function(t){this.text=t;this.rate=1};Object.defineProperty(window,'speechSynthesis',{value:{pending:false,cancel(){N.hush()},speak(u){N.speak(String(u.text),u.rate)}}})}
const click=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){if(this.download&&this.href.startsWith('blob:')){const n=this.download;fetch(this.href).then(r=>r.text()).then(t=>N.saveFile(n,t))}else click.call(this)};
Object.defineProperty(navigator,'clipboard',{configurable:true,value:{writeText:async t=>N.copy(String(t))}});
})();
