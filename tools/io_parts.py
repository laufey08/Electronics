import json
S={}; P=[]
def seg(cx,cy,w=2.0,h=3.4):
    k=0.28; s=0.35 # slant
    def x(a,b): return round(cx+a+s*(-b/h),2)
    pts={'a':(-w,-h,w,-h),'b':(w,-h,w,0),'c':(w,0,w,h),'d':(-w,h,w,h),'e':(-w,0,-w,h),'f':(-w,-h,-w,0),'g':(-w,0,w,0)}; out={}
    for n,(x0,y0,x1,y1) in pts.items():
        dx=(x1>x0)*0.35; dy=(y1>y0)*0.35
        a,b,c,d=x0+dx,y0+dy,x1-dx,y1-dy; out[n]=f"L {x(a,b)} {round(cy+b,2)} {x(c,d)} {round(cy+d,2)}"
    out['dp']=f"C {round(cx+w+0.75,2)} {round(cy+h,2)} 0.3"; return out
def frame(x0,y0,x1,y1): return f"L {x0} {y0} {x1} {y0} {x1} {y1} {x0} {y1} {x0} {y0}"
def symbol(name,left,right,digits,width):
    # pins two units apart, body half width, digits in the middle
    rows=max(len(left),len(right)); top=-(rows-1); h=max(rows,5); pins=[];art=[frame(-width,-h,width,h)]
    for col,x in ((left,-width-2),(right,width+2)):
        for i,p in enumerate(col):
            if p=='-': continue
            y=top+2*i; pins.append(f"{p} {x} {y}"); e=-width if x<0 else width; art.append(f"L {x} {y} {e} {y}"); art.append(f"T {e+(1.1 if x<0 else -1.1)} {y} {p}")
    S[name]={"pins":pins,"art":art+digits}
SEG=list("abcdefg")+["dp"]
# one digit
symbol("seg7_1cc",SEG,["-","-","-","-","-","-","-","CC"],[f"@{k} {v}" for k,v in seg(0.2,0).items()],5)
symbol("seg7_1ca",SEG,["CA"],[f"@{k} {v}" for k,v in seg(0.2,0).items()],5)
def many(n,left,right,gap,width,name):
    d=[]
    for q in range(n): d+= [f"@{q+1}{k} {v}" for k,v in seg((q-(n-1)/2)*gap,0,1.6,2.8).items()]
    symbol(name,left,right,d,width)
L2=[f"{k}1" for k in SEG]; R2=[f"{k}2" for k in SEG]
many(2,L2+["CC1"],R2+["CC2"],5.2,7,"seg7_2cc"); many(2,["CA1"]+L2,["CA2"]+R2,5.2,7,"seg7_2ca")
many(4,SEG,["-","-","CC1","CC2","CC3","CC4"],5.2,12.5 and 13,"seg7_4cc"); many(4,SEG,["-","-","CA1","CA2","CA3","CA4"],5.2,13,"seg7_4ca")
# bar graph
S["bar10"]={"pins":[f"A{i+1} -5 {2*i-9}" for i in range(10)]+[f"K{i+1} 5 {2*i-9}" for i in range(10)],"art":[frame(-3,-10.5,3,10.5)]+[f"L -5 {2*i-9} -3 {2*i-9}" for i in range(10)]+[f"L 3 {2*i-9} 5 {2*i-9}" for i in range(10)]+[f"@{i+1} L -1.6 {2*i-9} 1.6 {2*i-9}" for i in range(10)]}
# matrix: rows on the left, columns below
S["matrix8"]={"pins":[f"R{i+1} -11 {2*i-7}" for i in range(8)]+[f"C{i+1} {2*i-7} 11" for i in range(8)],"art":[frame(-9,-9,9,9)]+[f"L -11 {2*i-7} -9 {2*i-7}" for i in range(8)]+[f"L {2*i-7} 11 {2*i-7} 9" for i in range(8)]+[f"@{r+1}{c+1} C {2*c-7} {2*r-7} 0.62" for r in range(8) for c in range(8)]}
S["lamp"]={"pins":["1 0 -3","2 0 3"],"art":["C 0 0 1.5","L 0 -3 0 -1.5","L 0 1.5 0 3","L -1.06 -1.06 1.06 1.06","L -1.06 1.06 1.06 -1.06"]}
S["motor"]={"pins":["1 0 -4","2 0 4"],"art":["C 0 0 2.4","L 0 -4 0 -2.4","L 0 2.4 0 4","T 0 0 M"]+[f"~turn {l}" for l in ("L 0 -2.2 0 -1.3","L 1.91 1.1 1.13 0.65","L -1.91 1.1 -1.13 0.65")]+["T -1 -3.2 +"]}
S["fan"]={"pins":["1 0 -4","2 0 4"],"art":[frame(-2.6,-2.6,2.6,2.6),"C 0 0 0.45","L 0 -4 0 -2.6","L 0 2.6 0 4","T -1 -3.4 +"]+[f"%turn {l}" for l in ("L 0 -0.45 0.7 -1.3 0.3 -2.1 -0.4 -1.5 0 -0.45","L 0.39 0.23 0.78 1.26 1.67 1.31 1.5 0.4 0.39 0.23","L -0.39 0.23 -1.48 0.04 -1.97 0.79 -1.1 1.1 -0.39 0.23")]}
waves=["~sound A 1.2 0 1.6 -45 90","~sound A 1.2 0 2.4 -45 90","~sound A 1.2 0 3.2 -45 90"]
S["buzzer"]={"pins":["1 -2 -3","2 -2 3"],"art":["L -2 -3 -2 -1 -0.8 -1","L -2 3 -2 1 -0.8 1","L -0.8 -1.8 -0.8 1.8","A -0.8 0 1.8 -90 180","T -3 -2 +"]+waves}
S["speaker"]={"pins":["1 -2 -3","2 -2 3"],"art":["L -2 -3 -2 -0.6 -1 -0.6","L -2 3 -2 0.6 -1 0.6",frame(-1,-1,0,1),"L 0 -1 1.3 -2.1 1.3 2.1 0 1"]+[w.replace("A 1.2","A 1.4") for w in waves]}
coil=["L -3 -3 -3 -1","L -3 1 -3 3","L -4 -1 -2 -1 -2 1 -4 1 -4 -1","L -4 0.6 -2 -0.6"]
S["relay1"]={"pins":["L1 -3 -3","L2 -3 3","COM 3 3","NO1 3 -3"],"art":coil+["L 3 3 3 1.2","0L 3 1.2 1.2 -1","1L 3 1.2 3 -1.05","0L -2 0 2 0","1L -2 0 3 0","L 3 -3 3 -1.2","C 3 -1.2 0.15"]}
S["relay"]={"pins":["L1 -3 -3","L2 -3 3","COM 3 3","NC1 1 -3","NO1 5 -3"],"art":coil+["0L -2 0 2 0","1L -2 0 4 0","L 3 3 3 1.2","0L 3 1.2 1.15 -1.1","1L 3 1.2 4.85 -1.1","L 1 -3 1 -1.2","L 5 -3 5 -1.2","C 1 -1.2 0.15","C 5 -1.2 0.15"]}
S["relay2"]={"pins":["L1 -3 -3","L2 -3 3","COM1 3 3","NC1 1 -3","NO1 5 -3","COM2 9 3","NC2 7 -3","NO2 11 -3"],"art":coil+["0L -2 0 8 0","1L -2 0 10 0"]+[a.replace("?","") for d in (0,6) for a in (f"L {3+d} 3 {3+d} 1.2",f"0L {3+d} 1.2 {1.15+d} -1.1",f"1L {3+d} 1.2 {4.85+d} -1.1",f"L {1+d} -3 {1+d} -1.2",f"L {5+d} -3 {5+d} -1.2",f"C {1+d} -1.2 0.15",f"C {5+d} -1.2 0.15")]}
# ---------- parts
RED={"i1":0.001,"v1":1.7,"i2":0.02,"v2":2.0}
def disp(id,name,desc,sym,sp,pk,**k):
    P.append({"id":id,"name":name,"category":"Displays","group":k.pop("group"),"prefix":"DS","description":desc,"units":[{"symbol":sym}],"spice":sum(([f"d@_{n} <{a}> @_{n} $model",f"r@_{n} @_{n} <{c}> 1"] if not ca else [f"r@_{n} <{a}> @_{n} 1",f"d@_{n} @_{n} <{c}> $model"] for n,a,c,ca in sp),[]),"shows":{n:(f"light @_{n} <{c}>" if not ca else f"light <{a}> @_{n}") for n,a,c,ca in sp},"quality":"GENERIC","maker":"diode","data":{"i1":0.001,"v1":1.75,"i2":0.02,"v2":2.0,"bv":5,"cj":5e-11,"trr":1e-07},"packages":pk,"ratings":{"IF":0.02,"IFpeak":0.1},"keywords":k.pop("keys",["seven","segment","digit","number"])})
one="e d COM c dp b a COM f g"
for t,w in (("cc","cathode"),("ca","anode")):
    C=t.upper(); ca=t=="ca"
    disp(f"seg7_1_{t}",f"7-segment digit, common {w}",f"One 14 mm digit. The {'minus' if not ca else 'plus'} sides of all segments meet at {C}",f"seg7_1{t}",[(k,)+((k,C) if not ca else (C,k))+(ca,) for k in SEG],{"SEG7-1":one.replace("COM",C)},group="7-segment")
    G=[("green","Green",1.95,2.2),("blue","Blue",2.75,3.2)]
    for c,Cn,v1,v2 in G: P.append({"id":f"seg7_1_{t}_{c}","base":f"seg7_1_{t}","name":f"{Cn} 7-segment digit, common {w}","data":{"v1":v1,"v2":v2}})
    disp(f"seg7_2_{t}",f"2-digit 7-segment, common {w}","Two digits, every segment on its own pin",f"seg7_2{t}",[(f"{q}{k}",)+((f"{k}{q}",f"{C}{q}") if not ca else (f"{C}{q}",f"{k}{q}"))+(ca,) for q in (1,2) for k in SEG],{"SEG7-2":f"e1 d1 c1 dp1 e2 d2 g2 c2 dp2 b2 a2 f2 {C}2 {C}1 b1 a1 g1 f1"},group="7-segment")
    disp(f"seg7_4_{t}",f"4-digit 7-segment, common {w}","The digits share their segment pins, so they are lit one after the other, fast enough that all seem on",f"seg7_4{t}",[(f"{q}{k}",)+((k,f"{C}{q}") if not ca else (f"{C}{q}",k))+(ca,) for q in range(1,5) for k in SEG],{"SEG7-4":f"e d dp c g {C}4 b {C}3 {C}2 f a {C}1"},group="7-segment",keys=["seven","segment","digit","number","clock","multiplex"])
disp("bargraph","Bargraph, 10 LEDs","Ten separate LED bars in one row","bar10",[(f"{i}",f"A{i}",f"K{i}",False) for i in range(1,11)],{"BAR-10":" ".join([f"A{i}" for i in range(1,11)]+[f"K{i}" for i in range(10,0,-1)])},group="Bars and dots",keys=["level","meter","bar"])
P.append({"id":"bargraph_green","base":"bargraph","name":"Green bargraph, 10 LEDs","data":{"v1":1.95,"v2":2.2}})
order="R5 R7 C2 C3 R8 C5 R6 R3 R1 C4 C6 R4 C1 R2 C7 C8"
disp("matrix_8x8_cc","8x8 LED matrix, row cathode","64 LEDs. One lights when its column is high and its row is low","matrix8",[(f"{r}{c}",f"C{c}",f"R{r}",False) for r in range(1,9) for c in range(1,9)],{"DOT-8x8":order},group="Bars and dots",keys=["dot","1088AS","788AS"])
disp("matrix_8x8_ca","8x8 LED matrix, row anode","64 LEDs. One lights when its row is high and its column is low","matrix8",[(f"{r}{c}",f"R{r}",f"C{c}",True) for r in range(1,9) for c in range(1,9)],{"DOT-8x8":order},group="Bars and dots",keys=["dot","1088BS","788BS"])
f=lambda k,l,d,u="": {"key":k,"label":l,"default":d,"unit":u}
P.append({"id":"lamp","name":"Filament lamp","category":"Lamps and motors","group":"Lamps","prefix":"LA","description":"Cold, its resistance is about a tenth, so it draws a surge when switched on. Glows with the heat of its wire","fields":[f("value","Rated voltage","12","V"),f("watt","Rated power","3","W")],"units":[{"symbol":"lamp"}],
 "spice":["v@_s <1> @_a 0","b@ @_a <2> i=v(@_a,<2>)/({=value*value/watt}*pow(max(v(@_t),0.05),1.2))","b@_h 0 @_t i=v(@_a,<2>)*i(v@_s)/{watt}-(pow(v(@_t),4)-0.00015)","c@_t @_t 0 0.2"],
 "shows":{"light":"hot @_t 0"},"quality":"GENERIC","packages":{"LAMP-E10":"1 2"},"keywords":["bulb","incandescent","light"]})
motor=lambda **k: dict({"category":"Lamps and motors","group":"Motors","prefix":"M"},**k)
MS=["r@ <1> @_a {=value/istall}","l@ @_a @_b {lcoil}","v@_s @_b @_e 0","b@_e @_e <2> v={=(value-value*inone/istall)*60/rpm}*v(@_w)","v@_l @_l 0 {=inone+load*istall}","b@_t 0 @_w i=i(v@_s)-v(@_l)*tanh(v(@_w)*20)","c@_j @_w 0 {=tau*(value-value*inone/istall)*60/rpm*istall/value}"]
P.append(motor(id="motor_dc",name="DC motor",description="Small brushed motor. Turn the load knob to hold the shaft: it slows down and draws more current",fields=[f("value","Rated voltage","6","V"),f("rpm","Speed without load","9000","rpm"),f("inone","Current without load","60m","A"),f("istall","Current when held still","800m","A"),f("load","Load on the shaft","0"),f("lcoil","Winding inductance","1m","H"),f("tau","Time to reach speed","60m","s"),f("vmax","Most it can stand","12","V")],units=[{"symbol":"motor"}],spice=MS,shows={"turn":"turn @_w 0"},quality="GENERIC",packages={"MOTOR-130":"1 2"},keywords=["brushed","130"]))
P.append(motor(id="fan_dc",base="motor_dc",name="DC fan",description="40 mm fan. The air it moves is its load",fields=[f("value","Rated voltage","12","V"),f("rpm","Speed","5000","rpm"),f("inone","Current","90m","A"),f("istall","Current when held still","300m","A"),f("load","Something in its way","0"),f("lcoil","Winding inductance","5m","H"),f("tau","Time to reach speed","400m","s"),f("vmax","Most it can stand","13.8","V")],units=[{"symbol":"fan"}],quality="FUNCTIONAL",packages={"FAN-40":"1 2"},keywords=["cooling","blower"]))
P.append({"id":"buzzer_active","name":"Active buzzer","category":"Sound","prefix":"BZ","description":"Beeps by itself as soon as it has enough voltage","fields":[f("value","Rated voltage","5","V"),f("irated","Current at that voltage","25m","A"),f("vmax","Most it can stand","8","V")],"units":[{"symbol":"buzzer"}],
 "spice":["b@ <1> <2> i={irated}*max(v(<1>,<2>),0)/{value}*v(@_s)+1u*v(<1>,<2>)","b@_s @_s 0 v=0.5+0.5*tanh((v(<1>,<2>)/{value}-0.45)*25)"],"shows":{"sound":"level @_s 0"},"quality":"FUNCTIONAL","packages":{"BUZZER-12":"1 2"},"keywords":["beeper","alarm"]})
SND=lambda fields,**k: dict({"category":"Sound","fields":fields,"spice":["r@ <1> @_a {=value*0.85}","l@ @_a @_b {lcoil}","r@_p @_b <2> {=value*3}","l@_p @_b <2> {=value*3/(6.2832*fres*4)}","c@_p @_b <2> {=4/(6.2832*fres*value*3)}"],"quality":"GENERIC"},**k)
P.append(SND([f("value","Resistance","16","Ω"),f("fres","Loudest at","2k","Hz"),f("lcoil","Coil inductance","300u","H"),f("irated","Current at full loudness","50m","A")],id="buzzer_passive",name="Passive buzzer",prefix="BZ",description="A tiny speaker. It needs a square wave and is loudest near 2 kHz. DC only makes it click",units=[{"symbol":"buzzer"}],shows={"sound":"sound I<1> 0 1/irated"},packages={"BUZZER-12":"1 2"},keywords=["beeper","magnetic"]))
P.append(SND([f("value","Impedance","8","Ω"),f("fres","Resonance","250","Hz"),f("lcoil","Voice coil inductance","100u","H"),f("watt","Rated power","500m","W")],id="speaker",name="Speaker",prefix="LS",description="Small loudspeaker with its voice coil and cone resonance",units=[{"symbol":"speaker"}],shows={"sound":"sound I<1> 0 sqrt(value/watt)"},packages={"SPEAKER-40":"1 2"},keywords=["loudspeaker"]))
P.append({"id":"piezo","name":"Piezo disc","category":"Sound","prefix":"BZ","description":"Ceramic disc: electrically a capacitor that rings near its resonance","fields":[f("value","Capacitance","20n","F"),f("fres","Resonance","4k","Hz"),f("irated","Current at full loudness","5m","A")],"units":[{"symbol":"buzzer"}],"spice":["c@ <1> <2> {value}","l@_m <1> @_a {=1/(39.48*fres*fres*value/8)}","c@_m @_a @_b {=value/8}","r@_m @_b <2> {=8/(6.2832*fres*value*15)}"],"shows":{"sound":"sound I<1> 0 1/irated"},"quality":"GENERIC","packages":{"PIEZO-27":"1 2"},"keywords":["buzzer","knock","sensor"]})
RF=[f("value","Coil voltage","5","V"),f("rcoil","Coil resistance","70","Ω"),f("lcoil","Coil inductance","100m","H"),f("tms","Switching delay","3m","s")]
drive=["l@ <L1> @_m {lcoil}","r@ @_m @_n {rcoil}","v@_c @_n <L2> 0","b@ @_c 0 v=abs(i(v@_c))*{rcoil}","r@_d @_c @_d 1k","c@_d @_d 0 {=tms/1k}"]
mod=[".model m@ sw(vt={=value*0.45} vh={=value*0.25} ron=0.1 roff=1e9)",".model n@ sw(vt={=-value*0.45} vh={=value*0.25} ron=0.1 roff=1e9)"]
arm=["v@_1 @_1 0 1","r@_y @_y 0 1k","s@_y @_1 @_y @_d 0 m@"]
def relay(poles,nc): return drive+[l for p in poles for l in ([f"s@_o{p} <COM{p}> <NO{p or 1}> @_d 0 m@"]+([f"s@_c{p} <COM{p}> <NC{p or 1}> 0 @_d n@"] if nc else []))]+arm+(mod if nc else mod[:1])
D="Pulls in at 70 % and drops out at 20 % of coil voltage"
Y={"state":"level @_y 0"}
def rl(id,name,coil,ohm,sym=None,poles=None,nc=True,pk=None,base=None):
    F=[dict(x) for x in RF]; F[0]["default"]=coil; F[1]["default"]=ohm
    p={"id":id,"name":name,"category":"Switches","group":"Relays"}
    if base: p.update(base=base,fields=F)
    else: p.update(prefix="K",description=D,fields=F,units=[{"symbol":sym}],spice=relay(poles,nc),shows=Y,quality="GENERIC",packages=pk)
    P.append(p)
rl("relay","Relay, changeover (SPDT), 5 V","5","70","relay",[""],True,{"RELAY-SRD":"L1 COM L2 NO1 NC1"})
rl("relay_12v","Relay, changeover (SPDT), 12 V","12","400",base="relay")
rl("relay_spst","Relay, on-off (SPST), 5 V","5","70","relay1",[""],False,{"RELAY-SRD-A":"L1 COM L2 NO1"})
rl("relay_spst_12v","Relay, on-off (SPST), 12 V","12","400",base="relay_spst")
rl("relay_dpdt","Relay, double changeover (DPDT), 5 V","5","50","relay2",["1","2"],True,{"RELAY-DIP":"L1 COM1 NC1 NO1 NO2 NC2 COM2 L2"})
rl("relay_dpdt_12v","Relay, double changeover (DPDT), 12 V","12","288",base="relay_dpdt")
d=lambda o: json.dumps(o,ensure_ascii=False)
R="library/src/main/resources/library/"
open(R+"io.json","w").write('{\n"symbols": {\n'+",\n".join(f'  {d(k)}: {d(v)}' for k,v in S.items())+'\n},\n"parts": [\n'+",\n".join("  "+d(p) for p in P)+'\n]\n}\n')
# the relay and its symbol move here
for n in ("basic","symbols"):
    break
    L=open(R+n+".json").read().split("\n"); K=[l for l in L if not (l.startswith('  {"id": "relay"') or l.startswith('  "relay":'))]; assert len(L)-len(K)==1,n
    open(R+n+".json","w").write("\n".join(K))
