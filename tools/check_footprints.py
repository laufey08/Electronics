#!/usr/bin/env python3
"""Compares BENCH's footprints with KiCad's, as a second source. Nothing of KiCad goes into the app.

  ./gradlew :pcb:test                      writes pcb/build/footprints.txt
  python3 -I tools/check_footprints.py <folder of kicad-footprints>

Each line of PAIRS is ours = theirs. '~' before the name compares only positions, because the pins are numbered differently.
'^' also turns theirs over: KiCad's Uno lies face down on the board, ours is the board that lies over a Uno (a shield).
"""
import glob, re, sys, os
PAIRS = """
AXIAL-10.16=Resistor_THT/R_Axial_DIN0207_L6.3mm_D2.5mm_P10.16mm_Horizontal
AXIAL-7.62=Resistor_THT/R_Axial_DIN0204_L3.6mm_D1.6mm_P7.62mm_Horizontal
0201=Resistor_SMD/R_0201_0603Metric
0402=Resistor_SMD/R_0402_1005Metric
0603=Resistor_SMD/R_0603_1608Metric
0805=Resistor_SMD/R_0805_2012Metric
1206=Resistor_SMD/R_1206_3216Metric
1210=Resistor_SMD/R_1210_3225Metric
2010=Resistor_SMD/R_2010_5025Metric
2512=Resistor_SMD/R_2512_6332Metric
DISC-5.08=Capacitor_THT/C_Disc_D6.0mm_W2.5mm_P5.00mm
DISC-2.54=Capacitor_THT/C_Disc_D5.0mm_W2.5mm_P2.50mm
DISC-7.5=Capacitor_THT/C_Disc_D9.0mm_W5.0mm_P7.50mm
DISC-10=Capacitor_THT/C_Disc_D11.0mm_W5.0mm_P10.00mm
DISC-3.4=OptoDevice/R_LDR_5.1x4.3mm_P3.4mm_Vertical
RADIAL-2.5=Capacitor_THT/CP_Radial_D6.3mm_P2.50mm
RADIAL-5.0=Capacitor_THT/CP_Radial_D10.0mm_P5.00mm
CAN-6.3=Capacitor_SMD/CP_Elec_6.3x7.7
TANT-A=Capacitor_Tantalum_SMD/CP_EIA-3216-18_Kemet-A
TANT-B=Capacitor_Tantalum_SMD/CP_EIA-3528-21_Kemet-B
TANT-C=Capacitor_Tantalum_SMD/CP_EIA-6032-28_Kemet-C
TANT-D=Capacitor_Tantalum_SMD/CP_EIA-7343-31_Kemet-D
SMD-L-12=Inductor_SMD/L_12x12mm_H8mm
SMD-L-6=Inductor_SMD/L_6.3x6.3_H3
BOX-5.08=Capacitor_THT/C_Rect_L7.2mm_W3.5mm_P5.00mm_FKS2_FKP2_MKS2_MKP2
BOX-10=Capacitor_THT/C_Rect_L13.0mm_W5.0mm_P10.00mm_FKS3_FKP3_MKS4
BOX-15=Capacitor_THT/C_Rect_L18.0mm_W7.0mm_P15.00mm_FKS3_FKP3
BOX-22.5=Capacitor_THT/C_Rect_L26.5mm_W8.5mm_P22.50mm_MKS4
~POT-9MM=Potentiometer_THT/Potentiometer_Alps_RK09K_Single_Vertical
TRIM-3386=Potentiometer_THT/Potentiometer_Bourns_3386P_Vertical
TRIM-3296=Potentiometer_THT/Potentiometer_Bourns_3296W_Vertical
XTAL-3x8=Crystal/Crystal_C38-LF_D3.0mm_L8.0mm_Vertical
HC-49=Crystal/Crystal_HC49-4H_Vertical
SIP-9=Resistor_THT/R_Array_SIP9
DO-35=Diode_THT/D_DO-35_SOD27_P7.62mm_Horizontal
DO-41=Diode_THT/D_DO-41_SOD81_P10.16mm_Horizontal
DO-15=Diode_THT/D_DO-15_P12.70mm_Horizontal
DO-201AD=Diode_THT/D_DO-201AD_P15.24mm_Horizontal
SOD-123=Diode_SMD/D_SOD-123
SOD-323=Diode_SMD/D_SOD-323
SMA=Diode_SMD/D_SMA
SMB=Diode_SMD/D_SMB
SMC=Diode_SMD/D_SMC
LED-3MM=LED_THT/LED_D3.0mm
LED-5MM=LED_THT/LED_D5.0mm
LED-10MM=LED_THT/LED_D10.0mm
LED-5MM-3=LED_THT/LED_D5.0mm-3
LED-5MM-4=LED_THT/LED_D5.0mm-4_RGB_Wide_Pins
LED-5050=LED_SMD/LED_WS2812B_PLCC4_5.0x5.0mm_P3.2mm
BRIDGE-WOB=Diode_THT/Diode_Bridge_Round_D9.8mm
DIP-4-BRIDGE=Diode_THT/Diode_Bridge_DIP-4_W7.62mm_P5.08mm
KBP=Diode_THT/Diode_Bridge_Vishay_KBPM
TO-92=Package_TO_SOT_THT/TO-92_Inline_Wide
TO-18=Package_TO_SOT_THT/TO-18-3
TO-126=Package_TO_SOT_THT/TO-126-3_Vertical
TO-220=Package_TO_SOT_THT/TO-220-3_Vertical
TO-247=Package_TO_SOT_THT/TO-247-3_Vertical
TO-3=Package_TO_SOT_THT/TO-3
TO-220-5=Package_TO_SOT_THT/TO-220-5_P3.4x3.7mm_StaggerOdd_Lead3.8mm_Vertical
MULTIWATT-15=Package_TO_SOT_THT/TO-220-15_P2.54x5.08mm_StaggerOdd_Lead4.58mm_Vertical
SOT-23=Package_TO_SOT_SMD/SOT-23
SOT-23-5=Package_TO_SOT_SMD/SOT-23-5
SOT-23-6=Package_TO_SOT_SMD/SOT-23-6
SOT-223=Package_TO_SOT_SMD/SOT-223-3_TabPin2
SOT-89=Package_TO_SOT_SMD/SOT-89-3
DPAK=Package_TO_SOT_SMD/TO-252-2
D2PAK=Package_TO_SOT_SMD/TO-263-2
TO-263-5=Package_TO_SOT_SMD/TO-263-5_TabPin3
DIP-4=Package_DIP/DIP-4_W7.62mm
DIP-8=Package_DIP/DIP-8_W7.62mm
DIP-14=Package_DIP/DIP-14_W7.62mm
DIP-24=Package_DIP/DIP-24_W15.24mm
DIP-28=Package_DIP/DIP-28_W15.24mm
DIP-28N=Package_DIP/DIP-28_W7.62mm
DIP-40=Package_DIP/DIP-40_W15.24mm
~DIP-8-OSC=Oscillator/Oscillator_DIP-8
SOIC-8=Package_SO/SOIC-8_3.9x4.9mm_P1.27mm
SOIC-14=Package_SO/SOIC-14_3.9x8.7mm_P1.27mm
SOIC-16=Package_SO/SOIC-16_3.9x9.9mm_P1.27mm
SOIC-18=Package_SO/SOIC-18W_7.5x11.6mm_P1.27mm
SOIC-20=Package_SO/SOIC-20W_7.5x12.8mm_P1.27mm
SOIC-24=Package_SO/SOIC-24W_7.5x15.4mm_P1.27mm
SOIC-28=Package_SO/SOIC-28W_7.5x17.9mm_P1.27mm
SSOP-16=Package_SO/SSOP-16_5.3x6.2mm_P0.65mm
SSOP-20=Package_SO/SSOP-20_5.3x7.2mm_P0.65mm
SSOP-24=Package_SO/SSOP-24_5.3x8.2mm_P0.65mm
SSOP-28=Package_SO/SSOP-28_5.3x10.2mm_P0.65mm
TSSOP-8=Package_SO/TSSOP-8_4.4x3mm_P0.65mm
TSSOP-14=Package_SO/TSSOP-14_4.4x5mm_P0.65mm
TSSOP-16=Package_SO/TSSOP-16_4.4x5mm_P0.65mm
TSSOP-20=Package_SO/TSSOP-20_4.4x6.5mm_P0.65mm
TSSOP-24=Package_SO/TSSOP-24_4.4x7.8mm_P0.65mm
TSSOP-28=Package_SO/TSSOP-28_4.4x9.7mm_P0.65mm
MSOP-8=Package_SO/MSOP-8_3x3mm_P0.65mm
MSOP-10=Package_SO/MSOP-10_3x3mm_P0.5mm
TQFP-32=Package_QFP/TQFP-32_7x7mm_P0.8mm
TQFP-44=Package_QFP/TQFP-44_10x10mm_P0.8mm
LQFP-32=Package_QFP/LQFP-32_7x7mm_P0.8mm
LQFP-48=Package_QFP/LQFP-48_7x7mm_P0.5mm
LQFP-64=Package_QFP/LQFP-64_10x10mm_P0.5mm
LQFP-100=Package_QFP/LQFP-100_14x14mm_P0.5mm
QFN-16=Package_DFN_QFN/QFN-16-1EP_3x3mm_P0.5mm_EP1.75x1.75mm
QFN-20=Package_DFN_QFN/QFN-20-1EP_4x4mm_P0.5mm_EP2.5x2.5mm
QFN-24=Package_DFN_QFN/QFN-24-1EP_4x4mm_P0.5mm_EP2.65x2.65mm
QFN-32=Package_DFN_QFN/QFN-32-1EP_5x5mm_P0.5mm_EP3.1x3.1mm
QFN-48=Package_DFN_QFN/QFN-48-1EP_7x7mm_P0.5mm_EP5.15x5.15mm
DFN-8=Package_DFN_QFN/DFN-8-1EP_3x3mm_P0.65mm_EP*
BGA-100=Package_BGA/LFBGA-100_10x10mm_Layout10x10_P0.8mm
~TACT-6x6=Button_Switch_THT/SW_PUSH_6mm
BUZZER-12=Buzzer_Beeper/Buzzer_12x9.5RM7.6
~RELAY-SRD=Relay_THT/Relay_SPDT_SANYOU_SRD_Series_Form_C
~RELAY-SRD-A=Relay_THT/Relay_SPST_SANYOU_SRD_Series_Form_A
~RELAY-DIP=Relay_THT/Relay_DPDT_Omron_G5V-2
SW-DIP-8=Package_DIP/DIP-8_W7.62mm
~BARREL-JACK=Connector_BarrelJack/BarrelJack_Horizontal
HEADER-4=Connector_PinHeader_2.54mm/PinHeader_1x04_P2.54mm_Vertical
SOCKET-6=Connector_PinSocket_2.54mm/PinSocket_1x06_P2.54mm_Vertical
SCREW-3=TerminalBlock_Phoenix/TerminalBlock_Phoenix_MKDS-1,5-3-5.08_1x03_P5.08mm_Horizontal
JST-XH-3=Connector_JST/JST_XH_B3B-XH-A_1x03_P2.50mm_Vertical
JST-XH-2=Connector_JST/JST_XH_B2B-XH-A_1x02_P2.50mm_Vertical
JST-PH-3=Connector_JST/JST_PH_B3B-PH-K_1x03_P2.00mm_Vertical
~USB-A=Connector_USB/USB_A_Molex_67643_Horizontal
~USB-MICRO=Connector_USB/USB_Micro-B_Molex-105017-0001
~USB-C=Connector_USB/USB_C_Receptacle_GCT_USB4105-xx-A_16P_TopMnt_Horizontal
~DB9=Connector_Dsub/DSUB-9_Pins_Horizontal_P2.77x2.84mm_EdgePinOffset9.90mm_Housed_MountingHolesOffset11.32mm
IDC-10=Connector_IDC/IDC-Header_2x05_P2.54mm_Vertical
~BNC=Connector_Coaxial/BNC_Amphenol*Horizontal
^MODULE-UNO=Module/Arduino_UNO_R3
"""
def pads(f):
    s = open(f, encoding='utf8').read(); out = []
    for m in re.finditer(r'\(pad\s+"([^"]*)"\s+(\w+)\s+(\w+)(.*?)\n\t\)', s, re.S):
        b = m.group(4); at = re.search(r'\(at ([-\d. ]+)\)', b).group(1).split(); z = re.search(r'\(size ([-\d.]+) ([-\d.]+)\)', b); d = re.search(r'\(drill (?:oval )?([-\d.]+)', b)
        if '.Cu' not in b or m[2] == 'np_thru_hole': continue
        w, h = float(z[1]), float(z[2]); turn = float(at[2]) % 180 if len(at) > 2 else 0
        if abs(turn - 90) < 1: w, h = h, w
        out.append((m[1], float(at[0]), float(at[1]), w, h, float(d[1]) if d else 0.0))
    return out
TURNS = [lambda x, y: (x, y), lambda x, y: (y, -x), lambda x, y: (-x, -y), lambda x, y: (-y, x)]
def compare(a, b, numbers):
    """The best fit: largest distance of a pad to its partner, differences in size and hole. None when a pad has no partner."""
    best = None
    for t, turn in enumerate(TURNS):
        c = [(n, *turn(x, y), *((h, w) if t % 2 else (w, h)), d) for n, x, y, w, h, d in b]
        starts = [q for q in c if q[0] == a[0][0]] if numbers else c
        for o in starts:
            dx, dy = o[1] - a[0][1], o[2] - a[0][2]; far = 0; size = 0; hole = 0; pairs = []
            for p in a:
                near = [q for q in c if not numbers or q[0] == p[0]]
                if not near: return None
                q = min(near, key=lambda q: abs(q[1] - dx - p[1]) + abs(q[2] - dy - p[2])); pairs.append((p, q))
            mx = sum(q[1] - p[1] for p, q in pairs) / len(pairs); my = sum(q[2] - p[2] for p, q in pairs) / len(pairs)
            for p, q in pairs: far = max(far, abs(q[1] - mx - p[1]), abs(q[2] - my - p[2])); size = max(size, abs(p[3] - q[3]), abs(p[4] - q[4])); hole = max(hole, q[5] - p[5]) if q[5] > p[5] else max(hole, (p[5] - q[5]) / 2)
            # A fit that leaves two of ours on one of theirs is no fit.
            if len({(q[1], q[2]) for _, q in pairs}) < len(pairs): far += 9
            if best is None or far < best[0]: best = (far, size, hole, t)
    return best
def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__))); ours = {}
    for l in open(root + '/pcb/build/footprints.txt'):
        i, trust, p, _ = l.rstrip('\n').split('|'); ours[i] = [(q[0], *map(float, q[1:])) for q in (s.split(',') for s in p.split(' ')) if q[0] != '-']
    bad = 0; seen = 0
    for l in PAIRS.split():
        i, f = l.split('=', 1); numbers = i[0] not in '~^'; flip = -1 if i[0] == '^' else 1; i = i.lstrip('~^'); d, n = f.split('/', 1); files = sorted(glob.glob(f'{sys.argv[1]}/{d}.pretty/{n}.kicad_mod'))
        if not files: print(f'{i:14} no file {f}'); continue
        if i not in ours: print(f'{i:14} not one of ours'); continue
        k = min((r for r in ((compare(ours[i], [(n, x, flip * y, *r) for n, x, y, *r in pads(g)], numbers), os.path.basename(g)[:-10]) for g in files) if r[0]), key=lambda r: r[0][0], default=None); seen += 1
        if k is None: print(f'{i:14} pads do not match {[p[0] for p in ours[i]]} {sorted({p[0] for p in pads(files[0])})}'); bad += 1; continue
        (far, size, hole, t), g = k
        if far > 0.1 or size > 0.3 or hole > 0.12: print(f'{i:14} position {far:.2f} size {size:.2f} hole {hole:.2f}  {g}'); bad += 1
    print(f'{seen} compared, {bad} differ')
if __name__ == '__main__': main()
