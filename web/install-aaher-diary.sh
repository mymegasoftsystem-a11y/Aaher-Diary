#!/bin/bash
# Aaher Diary installer - paste this whole thing into your server SSH
set -e
APP=/opt/aaher-diary
mkdir -p $APP
cat > $APP/server.py <<'AAHER_EOF'
#!/usr/bin/env python3
"""Aaher Diary - simple web diary (description + amount), Python stdlib only."""
import csv, hashlib, io, json, os, sqlite3, time
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from http.cookies import SimpleCookie

BASE = os.path.dirname(os.path.abspath(__file__))
DB = os.path.join(BASE, "aaher.db")
PORT = int(os.environ.get("AAHER_PORT", "5002"))
PIN = os.environ.get("AAHER_PIN", "1234")
TOKEN = hashlib.sha256(("aaher-diary:" + PIN).encode()).hexdigest()


def db():
    c = sqlite3.connect(DB)
    c.row_factory = sqlite3.Row
    return c


with db() as c:
    c.execute("""CREATE TABLE IF NOT EXISTS entries(
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        description TEXT NOT NULL,
        amount REAL NOT NULL,
        checked INTEGER NOT NULL DEFAULT 0,
        created INTEGER NOT NULL)""")


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def send(self, code, body=b"", ctype="application/json; charset=utf-8", extra=None):
        if isinstance(body, (dict, list)):
            body = json.dumps(body, ensure_ascii=False).encode()
        elif isinstance(body, str):
            body = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def authed(self):
        ck = SimpleCookie(self.headers.get("Cookie", ""))
        return "ad" in ck and ck["ad"].value == TOKEN

    def body(self):
        n = int(self.headers.get("Content-Length") or 0)
        try:
            return json.loads(self.rfile.read(n) or b"{}")
        except Exception:
            return {}

    @staticmethod
    def clean(d):
        desc = str(d.get("description", "")).strip()[:500]
        try:
            amt = float(str(d.get("amount", "")).replace(",", "").replace("₹", ""))
        except ValueError:
            amt = None
        return desc, amt

    def do_GET(self):
        p = self.path.split("?")[0]
        if p in ("/", "/index.html"):
            with open(os.path.join(BASE, "index.html"), "rb") as f:
                return self.send(200, f.read(), "text/html; charset=utf-8")
        if not self.authed():
            return self.send(401, {"error": "login"})
        if p == "/api/entries":
            with db() as c:
                rows = [dict(r) for r in c.execute("SELECT * FROM entries ORDER BY id DESC")]
            return self.send(200, rows)
        if p == "/api/export.csv":
            out = io.StringIO()
            w = csv.writer(out)
            w.writerow(["No", "Description", "Amount", "Received", "Date"])
            tot = rec = 0
            with db() as c:
                for r in c.execute("SELECT * FROM entries ORDER BY id"):
                    w.writerow([r["id"], r["description"], r["amount"], "Yes" if r["checked"] else "No",
                                time.strftime("%d-%m-%Y %H:%M", time.localtime(r["created"]))])
                    tot += r["amount"]; rec += r["amount"] if r["checked"] else 0
            w.writerow([]); w.writerow(["", "Total (कुल)", tot]); w.writerow(["", "Received (मिला)", rec]); w.writerow([]); w.writerow(["", "Aaher Diary – Megasoft Bhusawal"])
            return self.send(200, "﻿" + out.getvalue(), "text/csv; charset=utf-8",
                             {"Content-Disposition": 'attachment; filename="AaherDiary_' + time.strftime("%Y-%m-%d_%H%M") + '.csv"'})
        self.send(404, {"error": "not found"})

    def do_POST(self):
        p = self.path.split("?")[0]
        if p == "/api/login":
            if str(self.body().get("pin", "")) == PIN:
                return self.send(200, {"ok": True}, extra={
                    "Set-Cookie": f"ad={TOKEN}; Path=/; Max-Age=31536000; HttpOnly; SameSite=Lax"})
            time.sleep(1)
            return self.send(403, {"error": "wrong pin"})
        if not self.authed():
            return self.send(401, {"error": "login"})
        if p == "/api/entries":
            desc, amt = self.clean(self.body())
            if not desc or amt is None:
                return self.send(400, {"error": "description and amount required"})
            with db() as c:
                cur = c.execute("INSERT INTO entries(description,amount,checked,created) VALUES(?,?,0,?)",
                                (desc, amt, int(time.time())))
            return self.send(200, {"id": cur.lastrowid})
        self.send(404, {"error": "not found"})

    def do_PUT(self):
        if not self.authed():
            return self.send(401, {"error": "login"})
        try:
            eid = int(self.path.rstrip("/").split("/")[-1])
        except ValueError:
            return self.send(404, {"error": "not found"})
        d = self.body()
        with db() as c:
            if "checked" in d:
                c.execute("UPDATE entries SET checked=? WHERE id=?", (1 if d["checked"] else 0, eid))
            if "description" in d or "amount" in d:
                desc, amt = self.clean(d)
                if not desc or amt is None:
                    return self.send(400, {"error": "description and amount required"})
                c.execute("UPDATE entries SET description=?, amount=? WHERE id=?", (desc, amt, eid))
        self.send(200, {"ok": True})

    def do_DELETE(self):
        if not self.authed():
            return self.send(401, {"error": "login"})
        try:
            eid = int(self.path.rstrip("/").split("/")[-1])
        except ValueError:
            return self.send(404, {"error": "not found"})
        with db() as c:
            c.execute("DELETE FROM entries WHERE id=?", (eid,))
        self.send(200, {"ok": True})


if __name__ == "__main__":
    print(f"Aaher Diary running on port {PORT}")
    ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
AAHER_EOF
cat > $APP/index.html <<'AAHER_EOF'
<!DOCTYPE html>
<html lang="hi">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
<meta name="theme-color" content="#8B1E3F">
<title>आहेर डायरी – Megasoft Bhusawal</title>
<style>
*{box-sizing:border-box}
body{margin:0;font-family:system-ui,"Noto Sans Devanagari",sans-serif;background:#FBF6EF;color:#222}
header{background:#8B1E3F;color:#fff;padding:12px 14px;position:sticky;top:0;z-index:5}
header h1{margin:0 0 6px;font-size:20px}
.tot{font-size:26px;font-weight:700}
.sub{display:flex;gap:14px;font-size:14px;margin-top:2px;opacity:.95}
.sub b{font-weight:600}
main{padding:10px;max-width:640px;margin:auto}
.card{background:#fff;border-radius:12px;padding:10px;box-shadow:0 1px 3px #0002;margin-bottom:10px}
input,select,button{font:inherit;font-size:17px}
input{width:100%;padding:11px;border:1px solid #ccc;border-radius:9px;margin:4px 0}
.row{display:flex;gap:8px;align-items:center}
.row>*{flex:1}
button{border:0;border-radius:9px;padding:11px 14px;cursor:pointer}
.mic{width:100%;background:#1B8A5A;color:#fff;font-size:21px;font-weight:700;padding:15px;margin-top:6px}
.mic.on{background:#C0392B;animation:p 1s infinite}
@keyframes p{50%{opacity:.7}}
.save{background:#2F6FDE;color:#fff;flex:0 0 auto}
.go{background:#8B1E3F;color:#fff;flex:0 0 auto}
.heard{font-size:13px;color:#666;font-style:italic;min-height:18px;margin-top:4px}
.small{font-size:13px;color:#777}
.filters{display:flex;gap:6px;margin:6px 0}
.filters button{flex:1;background:#eee;padding:8px;font-size:15px}
.filters button.act{background:#8B1E3F;color:#fff}
.item{display:flex;align-items:center;gap:10px;background:#fff;border-radius:10px;padding:10px;margin-bottom:6px;box-shadow:0 1px 2px #0001}
.item.done{background:#EEF9F2}
.item input[type=checkbox]{width:26px;height:26px;margin:0;flex:0 0 auto}
.item .d{flex:1;min-width:0}
.item .d div:first-child{font-size:17px;font-weight:600;word-break:break-word}
.item.done .d div:first-child{text-decoration:line-through;color:#555}
.item .a{font-size:18px;font-weight:700;color:#C0392B;white-space:nowrap}
.item.done .a{color:#1B8A5A}
.num{color:#999;font-size:12px}
.ed{background:#F3E6EA;padding:6px 10px;font-size:18px;flex:0 0 auto}
#login{position:fixed;inset:0;background:#FBF6EF;display:none;align-items:center;justify-content:center;z-index:20}
#login .card{width:300px;text-align:center}
#modal{position:fixed;inset:0;background:#0006;display:none;align-items:center;justify-content:center;z-index:10}
#modal .card{width:92%;max-width:420px}
.tools{display:flex;gap:6px;flex-wrap:wrap}
.tools button{background:#eee;font-size:15px;padding:8px 10px}
</style>
</head>
<body>

<div id="login"><div class="card">
  <h2>आहेर डायरी</h2><div class="small" style="margin-bottom:8px">Megasoft Bhusawal</div>
  <input id="pin" type="password" inputmode="numeric" placeholder="PIN">
  <button class="go" style="width:100%;margin-top:6px" onclick="login()">खोलें</button>
  <div id="lerr" class="small" style="color:#C0392B;margin-top:6px"></div>
</div></div>

<header>
  <h1>📒 आहेर डायरी <span style="float:right;font-size:13px;color:#FFD97A;margin-top:5px">Megasoft Bhusawal</span></h1>
  <div class="tot" id="tTotal">कुल (सभी) ₹0</div>
  <div class="sub"><span style="font-size:17px">✓ मिला <b id="tRec">₹0</b></span><span id="tCount">0 एंट्री</span></div>
</header>

<main>
  <div class="card">
    <button class="mic" id="micBtn" onclick="startMic()">🎤 बोलें</button>
    <div class="heard" id="heard">बोलें: नाम / गाँव / विवरण + रकम &nbsp;(जैसे: राम पाटील पुणे 501)</div>

    <div class="small" style="margin-top:6px">या कीबोर्ड के 🎤 से यहाँ बोलें / लिखें और ➜ दबाएँ:</div>
    <div class="row">
      <input id="quick" placeholder="राम पाटील पुणे 501" enterkeyhint="done">
      <button class="go" onclick="quickAdd()">➜</button>
    </div>

    <input id="desc" placeholder="विवरण (नाम, गाँव...)">
    <div class="row">
      <input id="amt" type="number" inputmode="decimal" placeholder="रकम ₹">
      <button class="save" onclick="saveForm()">सेव</button>
    </div>
    <div class="row small" style="margin-top:4px">
      <label style="flex:2"><input type="checkbox" id="auto" checked style="width:auto"> बोलने के बाद अपने-आप सेव</label>
      <select id="lang" style="flex:1;padding:6px;border-radius:8px">
        <option value="hi-IN">हिंदी</option>
        <option value="mr-IN">मराठी</option>
        <option value="en-IN">English</option>
      </select>
    </div>
  </div>

  <input id="search" placeholder="🔍 खोजें" oninput="render()">
  <div class="filters">
    <button data-f="all" class="act">सभी</button>
    <button data-f="rec">मिला ✓</button>
  </div>
  <div class="tools" style="margin-bottom:8px">
    <button onclick="location.href='/api/export.csv?t='+Date.now()">⬇ CSV डाउनलोड</button>
    <button onclick="shareWA()">WhatsApp शेयर</button>
  </div>
  <div id="list"></div>
  <p class="small" style="text-align:center">✏ = बदलें • ✓ = पैसा मिला<br><b>Megasoft Bhusawal</b></p>
</main>

<div id="modal"><div class="card">
  <h3 style="margin:4px 0">बदलें</h3>
  <input id="eDesc" placeholder="विवरण">
  <input id="eAmt" type="number" inputmode="decimal" placeholder="रकम ₹">
  <label class="small"><input type="checkbox" id="eChk" style="width:auto"> पैसा मिला ✓</label>
  <div class="row" style="margin-top:10px">
    <button style="background:#C0392B;color:#fff" onclick="delEntry()">हटाएँ</button>
    <button style="background:#eee" onclick="closeModal()">रद्द</button>
    <button class="save" onclick="saveEdit()">सेव</button>
  </div>
</div></div>

<script>
/* ---------- voice text -> description + amount ---------- */
const SMALL={},MULT={};
["zero","one","two","three","four","five","six","seven","eight","nine","ten","eleven","twelve","thirteen","fourteen","fifteen","sixteen","seventeen","eighteen","nineteen"].forEach((w,i)=>SMALL[w]=i);
["twenty","thirty","forty","fifty","sixty","seventy","eighty","ninety"].forEach((w,i)=>SMALL[w]=(i+2)*10);
const add=(v,...ws)=>ws.forEach(w=>SMALL[w]=v);
// Hindi
add(1,"एक");add(2,"दो");add(3,"तीन");add(4,"चार");add(5,"पांच","पाँच");add(6,"छह","छः");add(7,"सात");add(8,"आठ");add(9,"नौ");add(10,"दस");
add(11,"ग्यारह");add(12,"बारह");add(15,"पंद्रह");add(20,"बीस");add(25,"पच्चीस");add(30,"तीस");add(40,"चालीस");add(50,"पचास");add(60,"साठ");add(70,"सत्तर");add(75,"पचहत्तर");add(80,"अस्सी");add(90,"नब्बे");
// Marathi
add(2,"दोन");add(5,"पाच");add(6,"सहा");add(9,"नऊ");add(10,"दहा");add(11,"अकरा");add(12,"बारा");add(15,"पंधरा");add(25,"पंचवीस");add(40,"चाळीस");add(50,"पन्नास");add(75,"पंच्याहत्तर");add(80,"ऐंशी");add(90,"नव्वद");
add(1.5,"डेढ़","डेढ","दीड");add(2.5,"ढाई","अडीच");add(1.25,"सवा","सव्वा");
Object.assign(MULT,{hundred:100,sau:100,"सौ":100,"शंभर":100,thousand:1000,hazar:1000,"हजार":1000,"हज़ार":1000,lakh:1e5,lac:1e5,"लाख":1e5,crore:1e7,"करोड़":1e7,"करोड":1e7,"कोटी":1e7});
const HALF=new Set(["साढ़े","साडे","साढे"]);
const STOP=new Set(["rs","rupees","rupee","rupaye","inr","only","रुपये","रुपए","रुपया","रूपये","रु","रुपै","मात्र","फक्त","amount","रकम","राशि"]);
const isNum=t=>/^\d+(\.\d+)?$/.test(t)||t in SMALL||t in MULT||HALF.has(t);

function parse(raw){
  let s=(raw||"").replace(/[०-९]/g,d=>"०१२३४५६७८९".indexOf(d)).replace(/₹/g," ");
  s=s.replace(/(\d),(?=\d)/g,"$1").replace(/(\d)\s?k\b/gi,"$1 thousand").replace(/(\d)(\p{L})/gu,"$1 $2");
  s=s.replace(/[^\p{L}\p{M}\p{N}.\s]/gu," ");
  const words=[],low=[];
  for(let t of s.trim().split(/\s+/)){t=t.replace(/^\.+|\.+$/g,"");const l=t.toLowerCase();if(!t||STOP.has(l))continue;words.push(t);low.push(l);}
  let end=-1;for(let i=low.length-1;i>=0;i--){if(isNum(low[i])&&!HALF.has(low[i])){end=i;break;}}
  let amount=null;
  if(end>=0){let st=end;while(st>0&&(isNum(low[st-1])||low[st-1]==="and"))st--;
    amount=toNum(low.slice(st,end+1));words.splice(st,end-st+1);}
  let d=words.join(" ").trim();if(d)d=d[0].toUpperCase()+d.slice(1);
  return{description:d,amount};
}
function toNum(toks){let total=0,cur=0,any=false,half=false;
  for(const t of toks){
    if(HALF.has(t)){half=true;any=true;continue;}
    if(/^\d+(\.\d+)?$/.test(t)){cur+=parseFloat(t);any=true;}
    else if(t in SMALL){cur+=SMALL[t];any=true;}
    else if(t in MULT){const m=MULT[t];if(cur===0)cur=1;if(half){cur+=.5;half=false;}
      if(m===100)cur*=100;else{total+=cur*m;cur=0;}any=true;}
  }
  if(half)cur+=.5;return any?total+cur:null;}

/* ---------- data ---------- */
let entries=[],filter="all",editing=null;
const $=id=>document.getElementById(id);
const fmt=n=>"₹"+Number(n).toLocaleString("en-IN",{maximumFractionDigits:2});
async function api(method,url,body){
  const r=await fetch(url,{method,headers:{"Content-Type":"application/json"},body:body?JSON.stringify(body):undefined});
  if(r.status===401){$("login").style.display="flex";throw new Error("login");}
  if(!r.ok)throw new Error((await r.json()).error||"error");
  return r.json();
}
async function load(){entries=await api("GET","/api/entries");render();}
async function login(){
  const r=await fetch("/api/login",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({pin:$("pin").value})});
  if(r.ok){$("login").style.display="none";load();}else $("lerr").textContent="गलत PIN";
}
$("pin").addEventListener("keydown",e=>{if(e.key==="Enter")login();});

function render(){
  const q=$("search").value.trim().toLowerCase();
  const list=entries.filter(e=>(filter==="all"||!!e.checked)&&(!q||e.description.toLowerCase().includes(q)));
  let tot=0,rec=0,ls=0;entries.forEach(e=>{tot+=e.amount;if(e.checked)rec+=e.amount;});list.forEach(e=>ls+=e.amount);
  $("tTotal").textContent="कुल (सभी) "+fmt(tot);$("tRec").textContent=fmt(rec);
  $("tCount").textContent=list.length===entries.length?entries.length+" एंट्री":list.length+" एंट्री • "+fmt(ls);
  $("list").innerHTML="";
  for(const e of list){
    const div=document.createElement("div");div.className="item"+(e.checked?" done":"");
    const cb=document.createElement("input");cb.type="checkbox";cb.checked=!!e.checked;
    cb.onclick=async ev=>{ev.stopPropagation();await api("PUT","/api/entries/"+e.id,{checked:cb.checked});e.checked=cb.checked?1:0;render();};
    const d=document.createElement("div");d.className="d";
    const t=document.createElement("div");t.textContent=e.description;
    const m=document.createElement("div");m.className="num";
    m.textContent="#"+e.id+" • "+new Date(e.created*1000).toLocaleString("en-IN",{day:"2-digit",month:"short",hour:"2-digit",minute:"2-digit"});
    d.append(t,m);
    const a=document.createElement("div");a.className="a";a.textContent=fmt(e.amount);
    const ed=document.createElement("button");ed.textContent="✏";ed.className="ed";ed.onclick=ev=>{ev.stopPropagation();openModal(e);};
    div.append(cb,d,a,ed);div.onclick=()=>openModal(e);
    $("list").append(div);
  }
}
document.querySelectorAll(".filters button").forEach(b=>b.onclick=()=>{
  document.querySelectorAll(".filters button").forEach(x=>x.classList.remove("act"));b.classList.add("act");filter=b.dataset.f;render();});

async function addEntry(description,amount){
  await api("POST","/api/entries",{description,amount});
  $("desc").value="";$("amt").value="";$("quick").value="";
  $("heard").textContent="✅ सेव: "+description+" – "+fmt(amount);
  await load();
}
function saveForm(){
  const d=$("desc").value.trim(),a=parseFloat($("amt").value);
  if(!d){$("desc").focus();return alert("विवरण लिखें");}
  if(isNaN(a)){$("amt").focus();return alert("रकम लिखें");}
  addEntry(d,a);
}
function handleText(text){
  $("heard").textContent="सुना: \""+text+"\"";
  const r=parse(text);
  if(r.description)$("desc").value=r.description;
  if(r.amount!==null)$("amt").value=r.amount;
  if($("auto").checked&&r.description&&r.amount!==null)addEntry(r.description,r.amount);
  else if(r.amount===null){$("heard").textContent+=" – रकम नहीं मिली, लिखें और सेव दबाएँ";$("amt").focus();}
}
function quickAdd(){const t=$("quick").value.trim();if(t)handleText(t);}
$("quick").addEventListener("keydown",e=>{if(e.key==="Enter")quickAdd();});

/* ---------- mic ---------- */
const SR=window.SpeechRecognition||window.webkitSpeechRecognition;
$("lang").value=localStorage.getItem("lang")||"hi-IN";
$("lang").onchange=()=>localStorage.setItem("lang",$("lang").value);
function startMic(){
  if(!SR||!window.isSecureContext){
    $("heard").textContent="⚠ यह बटन सिर्फ HTTPS पर चलता है। नीचे वाले बॉक्स में कीबोर्ड का 🎤 दबाकर बोलें।";
    $("quick").focus();return;
  }
  const rec=new SR();rec.lang=$("lang").value;rec.interimResults=false;rec.maxAlternatives=1;
  const btn=$("micBtn");btn.classList.add("on");btn.textContent="🎤 सुन रहा है...";
  rec.onresult=e=>handleText(e.results[0][0].transcript);
  rec.onerror=e=>{$("heard").textContent="⚠ माइक: "+e.error+" – नीचे वाले बॉक्स में कीबोर्ड का 🎤 इस्तेमाल करें";};
  rec.onend=()=>{btn.classList.remove("on");btn.textContent="🎤 बोलें";};
  rec.start();
}

/* ---------- edit ---------- */
function openModal(e){editing=e;$("eDesc").value=e.description;$("eAmt").value=e.amount;$("eChk").checked=!!e.checked;$("modal").style.display="flex";}
function closeModal(){$("modal").style.display="none";editing=null;}
async function saveEdit(){
  const d=$("eDesc").value.trim(),a=parseFloat($("eAmt").value);
  if(!d||isNaN(a))return alert("विवरण और रकम ज़रूरी है");
  await api("PUT","/api/entries/"+editing.id,{description:d,amount:a,checked:$("eChk").checked});
  closeModal();load();
}
async function delEntry(){
  if(!confirm("हटाएँ? "+editing.description+" – "+fmt(editing.amount)))return;
  await api("DELETE","/api/entries/"+editing.id);closeModal();load();
}
$("modal").onclick=e=>{if(e.target.id==="modal")closeModal();};

/* ---------- share ---------- */
function shareWA(){
  let tot=0,rec=0;const lines=entries.slice().reverse().map((e,i)=>{tot+=e.amount;if(e.checked)rec+=e.amount;
    return (i+1)+". "+e.description+" – "+fmt(e.amount)+(e.checked?" ✓":"");});
  const txt="📒 आहेर डायरी\n\n"+lines.join("\n")+"\n\nकुल: "+fmt(tot)+"\nमिला ✓: "+fmt(rec)+"\n\n— Megasoft Bhusawal";
  location.href="https://wa.me/?text="+encodeURIComponent(txt);
}

load().catch(()=>{});
</script>
</body>
</html>
AAHER_EOF
[ -f $APP/pin.env ] || echo "AAHER_PIN=1234" > $APP/pin.env
chmod 600 $APP/pin.env
cat > /etc/systemd/system/aaher-diary.service <<SVC
[Unit]
Description=Aaher Diary
After=network.target
[Service]
WorkingDirectory=$APP
EnvironmentFile=$APP/pin.env
Environment=AAHER_PORT=5002
ExecStart=$(command -v python3) $APP/server.py
Restart=always
RestartSec=3
[Install]
WantedBy=multi-user.target
SVC
systemctl daemon-reload
systemctl enable --now aaher-diary
systemctl restart aaher-diary
command -v ufw >/dev/null && ufw allow 5002/tcp >/dev/null 2>&1 || true
sleep 2
systemctl is-active aaher-diary && echo "OPEN: http://$(hostname -I | awk '{print $1}'):5002   PIN: $(cut -d= -f2 $APP/pin.env)"
