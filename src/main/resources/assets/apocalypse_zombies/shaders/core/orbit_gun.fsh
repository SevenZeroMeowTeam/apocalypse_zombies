#version 150

// ============================================================================
// 轨道炮「终焉轨道炮」TERMINUS RAILGUN v2.0 —— 原创解析 SDF 炮体（轨道维度近景演出）
// ----------------------------------------------------------------------------
// 移植自参考包 star_gun.fsh 的**技术路线**（只搬架构/参数，不搬代码）：
//   · 解析 SDF（sphere tracing）建模 + 超松弛（over-relaxed）步进
//   · GGX / 各向异性 GGX 金属着色 + 主光 + 环境补光 + 菲涅尔边缘光
//   · 充电波沿炮身自炮闩向炮口推进、开火闪光与后坐、弹丸波逐环点亮线圈
// **造型与配色全部原创**，与参考包无关（图纸见 railgun/03_设计方案_v2.md §3）：
//   八棱柱炮管（面板缝「电路」随波点亮）+ y±0.8 双导轨（内面通电发光）
//   + 13 圈加速线圈（每第 4 圈重型箍带 8 夹钳，各 4 辐条）
//   + 上下桁架脊（弦 + V 形斜撑）
//   + 炮口组：连接锥 / 16 孔散热护箍 / 三环阶梯喉部 / 24 径向鳍 / 透镜环
//     / 6 根向心聚焦爪（充能末段收拢）+ 爪尖聚焦环
//   + 后部：六棱接收机 + 桥楼（随机亮窗）+ 两侧各 3 电容 + 金箔反应堆
//     （球 + 约束环 + 6 支柱笼）+ 尾板 + 4 推进钟
//   + 4 片 X 排列散热板（开火后向外张开；右绿左红导航灯）
//   能量配色为「高热橙」（与动能弹/马赫环同色系），船身为石墨哑光装甲，
//   金属件为拉丝蓝钢；红只留给左舷导航灯（功能性点缀）。
//
// 坐标约定（炮身局部空间）：
//   +Z = 炮闩（后方），-Z = 炮口（前方），射线沿 -Z 射出。
//   炮口（束流原点）世界坐标 = (0, 0, -18)，与 rays pass 的 Muzzle 约定一致。
//
// 摄像机完全在 shader 空间：Java 每帧给 CamPos / CamForward / CamRight /
// CamUp / TanHalf / Aspect，片元逐像素重建视线方向。
//
// 约定：本文件不引用任何外部片段（MC 的 core 预处理器只认 moj_import），
// 全部辅助函数就地定义；所有 uniform 都在使用点之前声明。
// ============================================================================

uniform vec3 CamPos;        // 相机位置（炮身空间）
uniform vec3 CamForward;    // 相机前向（炮身空间）
uniform vec3 CamRight;      // 相机右向（炮身空间）
uniform vec3 CamUp;         // 相机上向（炮身空间）
uniform float TanHalf;      // 垂直视场半角正切
uniform float Aspect;       // 画面宽高比
uniform float PixelSize;    // 每像素的张切空间尺寸 = 2*TanHalf/画面高度
uniform float Charge;       // 充能 0..1
uniform float Fired;        // 开火后秒数；< 0 = 未开火
uniform float GameTime;     // 场景时间（秒）
uniform float Alpha;        // 全局不透明度

in vec2 vUV;                // NDC（-1..1），由顶点着色器给出
out vec4 fragColor;

// ---------------------------------------------------------------- 常量

const float PI = 3.14159265;
const float TAU = 6.2831853;

const float GUN_MUZZLE_Z = -18.0;   // 束流原点（聚焦爪尖端之内）
const float GUN_BREECH_Z = 7.0;     // 炮闩（充电波起点，反应堆区）
const int GUN_COILS = 13;           // 加速线圈数
const float GUN_COIL_Z0 = -13.0;    // 最前一圈（靠炮口）
const float GUN_COIL_STEP = 1.05;   // 圈距

const vec3 ARC = vec3(1.00, 0.60, 0.24);       // 高热橙（能量主色，与弹体同系）
const vec3 ARC_HOT = vec3(1.00, 0.92, 0.82);   // 白热
const vec3 KEY_COL = vec3(1.00, 0.88, 0.72);   // 恒星主光（暖白）
const vec3 FILL_COL = vec3(0.26, 0.40, 0.72);  // 星云补光（冷蓝）
const vec3 KEY_DIR = vec3(-0.4462, 0.6693, 0.5950);   // 主光方向（已归一）
const vec3 FILL_DIR = vec3(0.6000, -0.2000, -0.7746); // 补光方向（已归一）

// 材质编号（沿用「距离 + 材质」二元组的写法）
#define M_HULL   1.0   // 哑光装甲（护箍/接收机/尾板）
#define M_ARMOR  2.0   // 拉丝蓝钢（各向异性高光；爪尖充能时发白热）
#define M_COIL   3.0   // 加速线圈（带发光凹槽）
#define M_CHANNEL 4.0  // 指示灯 / 电容端盖（自发光）
#define M_CORE   5.0   // 发射透镜环（自发光）
#define M_DARK   6.0   // 橡胶、缆线、桁架撑、喷口
#define M_FIN    7.0   // 散热板（板条；开火后余热发红）
#define M_GOLD   8.0   // 金箔反应堆
#define M_NAV_G  9.0   // 右舷导航灯（绿）
#define M_NAV_R  10.0  // 左舷导航灯（红，慢闪）
#define M_TUBE   11.0  // 八棱柱炮管（面板缝「电路」随波点亮）
#define M_RAIL   12.0  // 导轨（内面通电发光）
#define M_BRIDGE 13.0  // 桥楼（随机亮窗）

// ---------------------------------------------------------------- 全局状态

float gTime = 0.0;
float gCharge = 0.0;
float gFired = -1.0;
float gRecoil = 0.0;
float gFlash = 0.0;
float gTail = 0.0;      // 聚焦爪收拢 0..1（充能末段）
float gPlate = 0.0;     // 散热板张开 0..1（开火后）
float gFlashL = 0.0;    // 开火点光的衰减（比视觉白爆更陡，防整帧冲白）
float gPix = 0.001;

// ---------------------------------------------------------------- 基础工具

float gunSq(float x) { return x * x; }

float gunSat(float x) { return clamp(x, 0.0, 1.0); }

float gunHash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float gunHash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float gunHash13(vec3 p) {
    p = fract(p * 0.3183099 + vec3(0.1, 0.2, 0.3));
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

/** 值噪声（自建前缀，避开 GLSL 内建名）。 */
float gunNoise2(vec2 x) {
    vec2 i = floor(x);
    vec2 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(gunHash12(i), gunHash12(i + vec2(1.0, 0.0)), f.x),
               mix(gunHash12(i + vec2(0.0, 1.0)), gunHash12(i + vec2(1.0, 1.0)), f.x), f.y);
}

// ---------------------------------------------------------------- SDF 图元

float gunSdBox(vec3 p, vec3 b) {
    vec3 q = abs(p) - b;
    return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0);
}

float gunSdRBox(vec3 p, vec3 b, float r) {
    vec3 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, max(q.y, q.z)), 0.0) - r;
}

float gunSdSeg(vec3 p, vec3 a, vec3 b, float r) {
    vec3 pa = p - a;
    vec3 ba = b - a;
    float h = clamp(dot(pa, ba) / dot(ba, ba), 0.0, 1.0);
    return length(pa - ba * h) - r;
}

/** 沿 z 轴的封口圆柱，半长 h。 */
float gunSdCylZ(vec3 p, float r, float h) {
    vec2 d = vec2(length(p.xy) - r, abs(p.z) - h);
    return min(max(d.x, d.y), 0.0) + length(max(d, 0.0));
}

/** 沿 z 轴的圆环面。 */
float gunSdTorusZ(vec3 p, float R, float r) {
    return length(vec2(length(p.xy) - R, p.z)) - r;
}

/** 沿 z 轴的封口截锥：z = -h 处半径 rFront，z = +h 处半径 rBack。 */
float gunSdConeZ(vec3 p, float h, float rFront, float rBack) {
    vec2 q = vec2(length(p.xy), p.z);
    vec2 k1 = vec2(rBack, h);
    vec2 k2 = vec2(rBack - rFront, 2.0 * h);
    vec2 ca = vec2(q.x - min(q.x, (q.y < 0.0) ? rFront : rBack), abs(q.y) - h);
    vec2 cb = q - k1 + k2 * clamp(dot(k1 - q, k2) / dot(k2, k2), 0.0, 1.0);
    float s = (cb.x < 0.0 && ca.y < 0.0) ? -1.0 : 1.0;
    return s * sqrt(min(dot(ca, ca), dot(cb, cb)));
}

/** 沿 z 轴的正八棱柱：apothem = r（面到轴的距离），半长 h。凸多面体 → 平面距离的 max 即精确 SDF。 */
float gunSdOctZ(vec3 p, float r, float h) {
    vec2 a = abs(p.xy);
    float d = max(max(a.x, a.y),
                  max(abs(a.x + a.y) * 0.7071068, abs(a.x - a.y) * 0.7071068)) - r;
    return max(d, abs(p.z) - h);
}

/** 沿 z 轴的正六棱柱（三组对平面的交）。 */
float gunSdHexZ(vec3 p, float r, float h) {
    float d0 = abs(p.x);
    float d1 = abs(p.x * 0.5 + p.y * 0.8660254);
    float d2 = abs(p.x * 0.5 - p.y * 0.8660254);
    return max(max(d0, max(d1, d2)) - r, abs(p.z) - h);
}

/** 并集：返回更近的那个（距离 + 材质）。 */
vec2 gunOpU(vec2 a, vec2 b) {
    return (a.x < b.x) ? a : b;
}

/** 把 xy 折进 k 等分的一个扇区（offset = 第一个分量的方位角）。 */
vec2 gunFoldK(vec2 p, float offset, float k) {
    float step = TAU / k;
    float a = atan(p.y, p.x) - offset;
    float m = floor(a / step + 0.5) * step;
    float ang = offset + m;
    float c = cos(ang);
    float s = sin(ang);
    return vec2(c * p.x + s * p.y, -s * p.x + c * p.y);
}

// ---------------------------------------------------------------- 炮体部件

/**
 * 一圈加速线圈。k = 0 最靠炮口。每第 4 圈（k%4==0）是重型箍：
 * 外径更大、更厚、带 8 个夹钳；每圈 4 根辐条接进炮管（对角布置避开导轨）。
 */
vec2 gunCoil(vec3 p, float k, bool lite) {
    float zc = GUN_COIL_Z0 + k * GUN_COIL_STEP;
    vec3 cp = p - vec3(0.0, 0.0, zc);
    float heavy = step(mod(k, 4.0), 0.5);
    // 管面 apothem 0.66、角部顶点 0.714：线圈必须明显凸出角部才读得到（v1 的 0.69 被管子吞了）
    float rr = mix(0.80, 0.95, heavy);
    float th = mix(0.11, 0.24, heavy) * 0.5;
    vec2 res = vec2(gunSdTorusZ(cp, rr, th), M_COIL);
    if (!lite) {
        // 四根辐条（折到 45° 对角扇区，避开 y±0.8 的导轨）
        vec2 fp = gunFoldK(cp.xy, PI * 0.25, 4.0);
        float spoke = gunSdBox(vec3(fp.x - (0.66 + rr) * 0.5, fp.y, cp.z),
                               vec3((rr - 0.66) * 0.5 + 0.04, 0.045, th + 0.02));
        res = gunOpU(res, vec2(spoke, M_ARMOR));
        if (heavy > 0.5) {
            // 重型箍的 8 个夹钳
            vec2 fq = gunFoldK(cp.xy, PI * 0.125, 8.0);
            float clampPad = gunSdRBox(vec3(fq.x - (rr + 0.10), fq.y, cp.z),
                                       vec3(0.12, 0.065, th + 0.06), 0.03);
            res = gunOpU(res, vec2(clampPad, M_ARMOR));
        }
    }
    return res;
}

/** 上/下桁架脊：一根弦 + 每段一根 V 形斜撑（最近两格求值）。 */
vec2 gunTruss(vec3 p, bool lite) {
    vec2 res = vec2(1e5, 0.0);
    for (int s = 0; s < 2; s++) {
        float side = (s == 0) ? 1.0 : -1.0;
        vec3 q = vec3(p.x, p.y * side, p.z);
        float chord = gunSdBox(q - vec3(0.0, 1.55, -5.20), vec3(0.055, 0.075, 7.35));
        res = gunOpU(res, vec2(chord, M_ARMOR));
        if (!lite) {
            const float ZA = -12.5;
            const float PER = 1.15;
            const float YA = 0.90;
            const float YB = 1.53;
            float i0 = clamp(floor((q.z - ZA) / PER), 0.0, 12.0);
            float i1 = clamp(i0 + 1.0, 0.0, 12.0);
            float v = 1e5;
            for (int c = 0; c < 2; c++) {
                float zi = ZA + ((c == 0) ? i0 : i1) * PER;
                float ym = (YA + YB) * 0.5;
                float zm = zi + PER * 0.5;
                v = min(v, gunSdSeg(q, vec3(0.0, YA, zi), vec3(0.0, ym, zm), 0.040));
                v = min(v, gunSdSeg(q, vec3(0.0, ym, zm), vec3(0.0, YB, zi + PER), 0.040));
            }
            res = gunOpU(res, vec2(v, M_DARK));
        }
    }
    return res;
}

/** 整门炮的距离场。lite = true 时省掉小零件（给环境光遮蔽用）。 */
vec2 gunMap(vec3 p, bool lite) {
    p.z -= gRecoil;

    // 粗包围盒：盒距离是真实距离的下界，可以安全大步前进
    float bound = gunSdBox(p - vec3(0.0, 0.0, -5.20), vec3(3.10, 3.10, 12.85));
    if (bound > 0.30) return vec2(bound, 0.0);

    vec2 res = vec2(1e5, 0.0);

    // ---- 1) 八棱柱炮管（z -13.5 → +2）
    float tube = gunSdOctZ(p - vec3(0.0, 0.0, -5.75), 0.66, 7.75);
    res = gunOpU(res, vec2(tube, M_TUBE));

    // ---- 2) 双导轨（y±0.85，内面通电发光；管面 0.66，靠体量读出「架在炮身上」）
    float railT = gunSdRBox(p - vec3(0.0, 0.85, -5.75), vec3(0.15, 0.14, 7.95), 0.03);
    float railB = gunSdRBox(p - vec3(0.0, -0.85, -5.75), vec3(0.15, 0.14, 7.95), 0.03);
    res = gunOpU(res, vec2(min(railT, railB), M_RAIL));

    // ---- 3) 加速线圈（只看最近两圈）
    float kf = (p.z - GUN_COIL_Z0) / GUN_COIL_STEP;
    float k0 = clamp(floor(kf + 0.5), 0.0, float(GUN_COILS - 1));
    res = gunOpU(res, gunCoil(p, k0, lite));
    float k1 = clamp(k0 + ((kf > k0) ? 1.0 : -1.0), 0.0, float(GUN_COILS - 1));
    if (k1 != k0) {
        res = gunOpU(res, gunCoil(p, k1, lite));
    }

    // ---- 4) 上下桁架脊
    res = gunOpU(res, gunTruss(p, lite));

    // ---- 5) 炮口组
    // 连接锥：炮管 → 护箍
    float cone = gunSdConeZ(p - vec3(0.0, 0.0, -13.55), 0.35, 1.02, 0.68);
    res = gunOpU(res, vec2(cone, M_ARMOR));
    // 重型护箍（外环 + 内孔；!lite 时在环面上减出 16 个散热孔）
    float collar = max(gunSdCylZ(p - vec3(0.0, 0.0, -14.30), 1.55, 0.42),
                       -gunSdCylZ(p - vec3(0.0, 0.0, -14.30), 0.88, 0.50));
    if (!lite) {
        vec2 fh = gunFoldK(p.xy, 0.0, 16.0);
        float hole = gunSdBox(vec3(fh.x - 1.24, fh.y, p.z + 14.30),
                              vec3(0.34, 0.13, 0.16));
        collar = max(collar, -hole);
    }
    float lip = max(gunSdCylZ(p - vec3(0.0, 0.0, -14.78), 1.62, 0.10),
                    -gunSdCylZ(p - vec3(0.0, 0.0, -14.78), 0.92, 0.14));
    res = gunOpU(res, vec2(min(collar, lip), M_HULL));
    // 三环阶梯喉部（中孔开放，束流可见）
    float t1 = max(gunSdCylZ(p - vec3(0.0, 0.0, -14.98), 1.04, 0.10),
                   -gunSdCylZ(p - vec3(0.0, 0.0, -14.98), 0.46, 0.13));
    float t2 = max(gunSdCylZ(p - vec3(0.0, 0.0, -15.22), 0.92, 0.09),
                   -gunSdCylZ(p - vec3(0.0, 0.0, -15.22), 0.44, 0.12));
    float t3 = max(gunSdCylZ(p - vec3(0.0, 0.0, -15.46), 0.80, 0.08),
                   -gunSdCylZ(p - vec3(0.0, 0.0, -15.46), 0.42, 0.11));
    res = gunOpU(res, vec2(min(t1, min(t2, t3)), M_ARMOR));
    if (!lite) {
        // 24 根径向散热鳍
        vec2 ff = gunFoldK(p.xy, PI / 24.0, 24.0);
        float fin = gunSdBox(vec3(ff.x - 0.92, ff.y, p.z + 15.20),
                             vec3(0.14, 0.028, 0.38));
        res = gunOpU(res, vec2(fin, M_ARMOR));
    }
    // 发射透镜环（M_CORE 自发光；中孔让束流穿过）
    float lens = max(gunSdCylZ(p - vec3(0.0, 0.0, -15.95), 0.46, 0.07),
                     -gunSdCylZ(p - vec3(0.0, 0.0, -15.95), 0.30, 0.10));
    res = gunOpU(res, vec2(lens, M_CORE));
    // 6 根向心聚焦爪（充能末段收拢）+ 爪尖聚焦环
    float br = mix(1.24, 1.12, gTail);
    float tr = mix(0.82, 0.66, gTail);
    vec2 fw = gunFoldK(p.xy, 0.0, 6.0);
    vec3 w6 = vec3(fw, p.z);
    float midR = (br + tr) * 0.5;
    float prong = min(gunSdSeg(w6, vec3(br, 0.0, -15.55), vec3(midR, 0.0, -16.55), 0.10),
                      gunSdSeg(w6, vec3(midR, 0.0, -16.55), vec3(tr, 0.0, -17.45), 0.075));
    res = gunOpU(res, vec2(prong, M_ARMOR));
    float focus = gunSdTorusZ(p - vec3(0.0, 0.0, -17.55), mix(0.78, 0.60, gTail), 0.05);
    res = gunOpU(res, vec2(focus, M_ARMOR));

    // ---- 6) 后部：六棱接收机 + 桥楼 + 电容组
    float recv = gunSdHexZ(p - vec3(0.0, 0.0, 2.80), 1.10, 0.80);
    res = gunOpU(res, vec2(recv, M_HULL));
    float bridge = gunSdRBox(p - vec3(0.0, 1.30, 3.30), vec3(0.42, 0.30, 1.05), 0.05);
    res = gunOpU(res, vec2(bridge, M_BRIDGE));
    if (!lite) {
        // 桥楼顶三枚指示灯
        for (int i = 0; i < 3; i++) {
            float z = 2.90 + float(i) * 0.40;
            float lamp = gunSdBox(p - vec3(0.0, 1.62, z), vec3(0.16, 0.04, 0.08));
            res = gunOpU(res, vec2(lamp, M_CHANNEL));
        }
        // 两侧各 3 根电容圆柱 + 端盖
        for (int i = 0; i < 3; i++) {
            float z = 2.90 + float(i) * 0.80;
            float cap = gunSdCylZ(vec3(abs(p.x) - 1.30, p.y, p.z - z), 0.20, 0.60);
            res = gunOpU(res, vec2(cap, M_DARK));
            float capTip = gunSdCylZ(vec3(abs(p.x) - 1.30, p.y, p.z - z - 0.62), 0.14, 0.03);
            res = gunOpU(res, vec2(capTip, M_CHANNEL));
        }
    }

    // ---- 7) 金箔反应堆：核心球 + 约束环 + 6 支柱笼
    float core = length(p - vec3(0.0, 0.0, 5.20)) - 0.85;
    res = gunOpU(res, vec2(core, M_GOLD));
    float ring = gunSdTorusZ(p - vec3(0.0, 0.0, 5.20), 1.05, 0.08);
    res = gunOpU(res, vec2(ring, M_GOLD));
    if (!lite) {
        vec2 fs = gunFoldK(p.xy, PI / 6.0, 6.0);
        vec3 s6 = vec3(fs, p.z);
        float cage = gunSdSeg(s6, vec3(0.85, 0.0, 5.20), vec3(1.20, 0.0, 5.20), 0.06);
        res = gunOpU(res, vec2(cage, M_DARK));
    }

    // ---- 8) 尾板 + 4 推进钟
    float plate = gunSdCylZ(p - vec3(0.0, 0.0, 6.15), 1.15, 0.12);
    res = gunOpU(res, vec2(plate, M_HULL));
    float bell = 1e5;
    {
        vec2 fb = gunFoldK(p.xy, PI * 0.25, 4.0);
        vec3 b4 = vec3(fb.x - 0.54, fb.y, p.z - 6.85);
        // 中空锥 = max(外锥, -内锥)；写成 min 会把「内锥以外的一切」变成负距离实体
        bell = max(gunSdConeZ(b4, 0.45, 0.34, 0.18),
                   -gunSdConeZ(b4, 0.45, 0.30, 0.10));
    }
    res = gunOpU(res, vec2(bell, M_DARK));

    // ---- 9) 4 片 X 排列散热板（开火后向外张开）+ 导航灯
    float pr = 1.95 + gPlate * 0.45;
    vec2 fp2 = gunFoldK(p.xy, PI * 0.25, 4.0);
    float wing = gunSdBox(vec3(fp2.x - pr, fp2.y, p.z - 5.40),
                          vec3(0.62, 0.028, 1.05));
    res = gunOpU(res, vec2(wing, M_FIN));
    if (!lite) {
        float navG = length(p - vec3(2.30, 2.30, 4.45)) - 0.075;
        res = gunOpU(res, vec2(navG, M_NAV_G));
        float navR = length(p - vec3(-2.30, 2.30, 4.45)) - 0.075;
        res = gunOpU(res, vec2(navR, M_NAV_R));
    }

    return res;
}

vec3 gunNormal(vec3 p) {
    const vec2 e = vec2(0.0016, -0.0016);
    return normalize(e.xyy * gunMap(p + e.xyy, false).x
                   + e.yyx * gunMap(p + e.yyx, false).x
                   + e.yxy * gunMap(p + e.yxy, false).x
                   + e.xxx * gunMap(p + e.xxx, false).x);
}

/** 射线与轴对齐盒求交，返回 (tNear, tFar)。 */
vec2 gunBoxHit(vec3 ro, vec3 rd, vec3 lo, vec3 hi) {
    vec3 inv = 1.0 / rd;
    vec3 t0 = (lo - ro) * inv;
    vec3 t1 = (hi - ro) * inv;
    vec3 tmin = min(t0, t1);
    vec3 tmax = max(t0, t1);
    return vec2(max(max(tmin.x, tmin.y), tmin.z), min(min(tmax.x, tmax.y), tmax.z));
}

/** 球体追踪（超松弛步进）。返回 (t, 材质)；未命中返回 (-1, 0)。 */
vec2 gunMarch(vec3 ro, vec3 rd, float tMax) {
    vec2 bx = gunBoxHit(ro, rd, vec3(-3.10, -3.10, -18.10 + gRecoil),
                                  vec3(3.10, 3.10, 7.60 + gRecoil));
    if (bx.y < max(bx.x, 0.0)) return vec2(-1.0, 0.0);
    float t = max(bx.x, 0.0);
    float end = min(bx.y, tMax);
    float omega = 1.20;
    float stride = 0.0;
    float before = 0.0;
    for (int i = 0; i < 150; i++) {
        vec2 h = gunMap(ro + rd * t, false);
        float radius = h.x * 0.82;
        bool overshot = omega > 1.0 && (radius + before < stride);
        if (overshot) {
            stride -= omega * stride;
            omega = 1.0;
        } else {
            float eps = max(gPix * t * 0.6, 0.0010);
            if (h.x < eps) return vec2(t, h.y);
            stride = radius * omega;
        }
        before = radius;
        t += stride;
        if (t > end) break;
    }
    return vec2(-1.0, 0.0);
}

/** 环境光遮蔽（4 抽样，省略小零件）。 */
float gunOcclusion(vec3 p, vec3 n) {
    float o = 0.0;
    float w = 1.0;
    for (int i = 1; i <= 4; i++) {
        float d = 0.09 * float(i) * float(i) * 0.5 + 0.03;
        o += (d - gunMap(p + n * d, true).x) * w;
        w *= 0.72;
    }
    return gunSat(1.0 - o * 1.9);
}

// ---------------------------------------------------------------- 表面与着色

struct GunMat {
    vec3 albedo;
    vec3 f0;
    float rough;
    float metal;
    float aniso;
    vec3 emit;
};

/** 充电波：返回 (已充能段亮度, 波前强度)。波自炮闩向炮口推进。 */
vec2 gunWave(float z) {
    float front = mix(GUN_BREECH_Z, GUN_MUZZLE_Z - 0.4, gCharge);
    float lit = smoothstep(front - 0.5, front + 0.9, z);
    float crest = exp(-gunSq((z - front) / 0.6));
    return vec2(lit, crest);
}

/** 弹丸波：开火后一圈亮带自炮口向炮尾扫过线圈（k 越大越靠炮闩）。 */
float gunShotWave(float z) {
    if (gFired < 0.0) return 0.0;
    float k = (z - GUN_COIL_Z0) / GUN_COIL_STEP;
    return exp(-gunSq((gFired * 60.0 - k) / 2.0)) * 8.0;
}

/** 板缝：按表面主轴投影出的网格线 + 面板编号。 */
float gunSeams(vec3 p, vec3 n, out float panel) {
    vec3 a = abs(n);
    vec2 uv = p.xy;
    if (a.x > a.y && a.x > a.z) uv = p.zy;
    else if (a.y > a.z) uv = p.xz;
    vec2 cell = vec2(0.72, 0.46);
    vec2 g = abs(fract(uv / cell) - 0.5) * cell;
    vec2 id = floor(uv / cell);
    panel = gunHash12(id + 7.0);
    float line = 1.0 - smoothstep(0.004, 0.010, min(g.x, g.y));
    return line;
}

/** 材质表。lp = 炮身局部坐标（不含后坐位移）。 */
GunMat gunMaterial(vec3 lp, vec3 n, float mat) {
    GunMat m;
    m.albedo = vec3(0.05);
    m.f0 = vec3(0.04);
    m.rough = 0.50;
    m.metal = 0.0;
    m.aniso = 0.0;
    m.emit = vec3(0.0);

    float panel;
    float seam = gunSeams(lp, n, panel);
    vec2 w = gunWave(lp.z);
    float lit = w.x;
    float crest = w.y;
    float grime = gunNoise2(lp.xy * 3.1 + lp.zz * 0.7);

    if (mat == M_HULL) {
        // 石墨哑光装甲：每块板略有色差，边缘有磨损
        m.albedo = vec3(0.085, 0.090, 0.104) * (0.78 + 0.44 * panel) * (0.88 + 0.24 * grime);
        m.rough = 0.54 + 0.18 * panel;
        m.metal = 0.20;
        m.f0 = vec3(0.05);
    } else if (mat == M_TUBE) {
        // 八棱柱炮管：每面中线一条「电路」缝，随波点亮 + 分段虚线
        float c = atan(lp.y, lp.x);
        float face = floor((c + PI * 0.125) / (PI * 0.25)) * (PI * 0.25);
        float dAng = atan(sin(c - face), cos(c - face));
        float stripe = 1.0 - smoothstep(0.03, 0.07, abs(dAng));
        float dash = 0.55 + 0.45 * smoothstep(0.30, 0.40, fract(lp.z * 0.85));
        m.albedo = vec3(0.095, 0.100, 0.112) * (0.80 + 0.40 * panel) * (0.88 + 0.24 * grime);
        m.metal = 0.55;
        m.f0 = vec3(0.30, 0.31, 0.34);
        m.rough = 0.40 + 0.15 * panel;
        m.emit += ARC * stripe * dash * (0.15 + 1.8 * lit);
        m.emit += ARC_HOT * stripe * crest * 2.2;
    } else if (mat == M_RAIL) {
        // 导轨：本体拉丝钢，内面（朝炮轴）通电发光，开火后有弹丸波扫过
        float brushed = gunNoise2(vec2(lp.z * 26.0, (lp.x + lp.y) * 760.0));
        m.albedo = vec3(0.30, 0.33, 0.38);
        m.f0 = vec3(0.50, 0.52, 0.56) * (0.90 + 0.12 * brushed);
        m.rough = 0.22 + 0.08 * grime;
        m.metal = 1.0;
        m.aniso = 0.5;
        float side = (lp.y > 0.0) ? 1.0 : -1.0;
        float inner = gunSat(abs(n.y) * 1.2) * step(0.0, -(n.y * side));
        m.emit += ARC * inner * (0.10 + 2.8 * lit + gunShotWave(lp.z) * 1.2);
        m.emit += ARC_HOT * inner * crest * 3.5;
        m.emit += ARC * 0.05;
    } else if (mat == M_COIL) {
        // 线圈：暗金属本体 + 内缘/端面凹槽里的电弧；弹丸波扫过时逐环点亮
        m.albedo = vec3(0.085, 0.092, 0.108);
        m.f0 = vec3(0.40, 0.41, 0.44);
        m.rough = 0.30 + 0.10 * grime;
        m.metal = 1.0;
        float r = length(lp.xy);
        // 发光带对准两种线圈的中径（v2 线圈 R=0.80/0.95 —— 旧的 0.72 带落空了）
        float rim = max(1.0 - smoothstep(0.0, 0.10, abs(r - 0.80)),
                        1.0 - smoothstep(0.0, 0.10, abs(r - 0.95)));
        float outer = smoothstep(0.99, 1.04, r);
        float groove = (1.0 - smoothstep(0.02, 0.06, abs(r - 1.02))) * gunSat(abs(n.z) * 1.6);
        float sw = gunShotWave(lp.z);
        float hum = 0.80 + 0.20 * sin(gTime * 26.0 + lp.z * 3.0);
        m.emit += ARC * rim * (0.06 + 2.2 * lit * hum + 7.0 * crest + sw);
        m.emit += ARC * outer * (0.08 + 1.2 * lit + 3.0 * crest + sw * 0.6);
        m.emit += ARC * groove * (0.10 + 1.4 * lit + 4.0 * crest + 0.5 * sw);
        m.emit += ARC_HOT * (rim + outer) * crest * 2.5;
    } else if (mat == M_CHANNEL) {
        // 指示灯 / 电容端盖
        m.albedo = vec3(0.02);
        m.f0 = vec3(0.07);
        m.rough = 0.10;
        m.metal = 0.0;
        float pulse = 0.75 + 0.25 * sin(gTime * 7.0 + lp.z * 2.0);
        m.emit += ARC * (0.10 + 2.4 * lit * pulse + 9.0 * crest);
        m.emit += ARC_HOT * crest * 3.0;
    } else if (mat == M_CORE) {
        // 发射透镜环：充能时由橙转白热，带高频微闪（v6.5: 峰值压到 2.2，M2 特写过曝 4.3%→<2%）
        float pulse = 0.80 + 0.20 * sin(gTime * 40.0);
        m.albedo = vec3(0.02);
        m.f0 = vec3(0.05);
        m.rough = 0.15;
        m.emit += mix(ARC, ARC_HOT, gCharge * gCharge) * (0.7 + 1.5 * gCharge) * pulse;
        m.emit += ARC_HOT * crest * 1.6;
    } else if (mat == M_GOLD) {
        // 金箔反应堆：褶皱噪声起伏的粗糙度 + 内部呼吸微光
        float crinkle = gunNoise2(lp.xy * 8.0 + lp.zz * 3.0);
        m.albedo = vec3(0.78, 0.58, 0.20);
        m.f0 = vec3(1.00, 0.78, 0.35);
        m.rough = 0.26 + 0.16 * crinkle;
        m.metal = 1.0;
        float breathe = 0.5 + 0.5 * sin(gTime * 2.4);
        m.emit += ARC * 0.22 * (0.35 + 0.65 * gCharge) * breathe;
    } else if (mat == M_FIN) {
        // 散热板：板条分缝；开火后余热沿板条发红（物理热，非警示色）
        float slat = 1.0 - smoothstep(0.06, 0.14, abs(fract(lp.z * 1.8) - 0.5) * 1.11);
        m.albedo = vec3(0.078, 0.082, 0.090) * (1.0 - 0.45 * slat);
        m.f0 = vec3(0.26);
        m.rough = 0.44;
        m.metal = 0.80;
        float heat = gunSat(1.0 - length(lp.xy) / 3.2);
        float hotAge = (gFired >= 0.0) ? exp(-gFired * 0.35) : 0.0;
        vec3 hot = mix(vec3(0.35, 0.03, 0.0), vec3(1.0, 0.42, 0.10), heat);
        m.emit += hot * heat * (0.10 + 0.45 * gCharge) * (0.7 + 0.3 * sin(gTime * 1.6 + lp.z));
        m.emit += vec3(1.0, 0.45, 0.12) * slat * heat * hotAge * 1.6;
    } else if (mat == M_NAV_G) {
        // 右舷导航灯（常亮绿）
        m.albedo = vec3(0.02);
        m.f0 = vec3(0.05);
        m.rough = 0.2;
        m.emit += vec3(0.15, 1.0, 0.30) * 2.2;
    } else if (mat == M_NAV_R) {
        // 左舷导航灯（红，慢闪 —— 唯一的红色点缀）
        float blink = step(0.72, fract(gTime * 0.5));
        m.albedo = vec3(0.02);
        m.f0 = vec3(0.05);
        m.rough = 0.2;
        m.emit += (vec3(1.0, 0.12, 0.08) * 3.0 + vec3(1.0, 0.12, 0.08) * 0.15) * blink;
    } else if (mat == M_BRIDGE) {
        // 桥楼：随机亮窗（表现尺度）
        vec2 wuv = vec2(lp.z * 3.5, lp.y * 6.0);
        vec2 cellId = floor(wuv);
        float rnd = gunHash12(cellId + 11.0);
        float win = step(0.60, rnd);
        float blink = 0.55 + 0.45 * sin(gTime * (1.0 + rnd * 2.0) + rnd * 6.2832);
        m.albedo = vec3(0.075, 0.080, 0.090) * (0.88 + 0.24 * grime);
        m.rough = 0.50;
        m.metal = 0.20;
        m.f0 = vec3(0.05);
        m.emit += vec3(1.0, 0.86, 0.62) * win * blink * 1.4;
    } else if (mat == M_ARMOR) {
        // 拉丝蓝钢；爪尖与聚焦环区（z < -16.8）充能末段 24Hz 电弧闪 + 白热
        float brushed = gunNoise2(vec2(lp.z * 26.0, (lp.x + lp.y) * 760.0));
        m.albedo = vec3(0.38, 0.41, 0.47);
        m.f0 = vec3(0.54, 0.55, 0.58) * (0.90 + 0.12 * brushed);
        m.rough = 0.15 + 0.11 * brushed + 0.10 * grime;
        m.metal = 1.0;
        m.aniso = 0.75;
        float tip = smoothstep(-16.80, -17.55, lp.z);
        float arrive = gunSat((gCharge - 0.45) * 2.0);
        // v6.5: 峰值 2.55→1.52 —— M2 特写里白热环占画面大，2.55 时过曝 4.3%
        m.emit += mix(ARC, ARC_HOT, arrive) * tip * (0.12 + 1.4 * arrive) * (0.75 + 0.25 * sin(gTime * 150.0));
    } else {
        // M_DARK：桁架撑、电容柱、喷口
        m.albedo = vec3(0.036, 0.038, 0.044) * (0.85 + 0.30 * grime);
        m.rough = 0.66;
        m.metal = 0.15;
        m.f0 = vec3(0.06);
        // 推进钟：开火瞬间的尾焰余晖
        float flare = (gFired >= 0.0) ? exp(-gFired * 2.5) : 0.0;
        m.emit += vec3(1.0, 0.55, 0.22) * smoothstep(6.35, 6.75, lp.z) * flare * 2.5;
    }

    m.albedo *= 1.0 - seam * 0.45;
    m.rough = min(m.rough + seam * 0.25, 1.0);
    return m;
}

/** 各向异性 GGX 的 D 项（Filament 形式）。 */
float gunDGGXAniso(float at, float ab, float ht, float hb, float nh) {
    float a2 = at * ab;
    vec3 v = vec3(ab * ht, at * hb, a2 * nh);
    float v2 = dot(v, v);
    float w2 = a2 / max(v2, 1e-8);
    return a2 * w2 * w2 * (1.0 / PI);
}

/** 各向异性 GGX 的 V 项（含 1/(4 NoL NoV) 因子）。 */
float gunVSmitAniso(float at, float ab, float tv, float bv, float tl, float bl, float nv, float nl) {
    float lv = nl * length(vec3(at * tv, ab * bv, nv));
    float ll = nv * length(vec3(at * tl, ab * bl, nl));
    return 0.5 / max(lv + ll, 1e-5);
}

/** 一次光照的 BRDF（已乘 NoL）。 */
vec3 gunBRDF(vec3 n, vec3 v, vec3 l, GunMat m) {
    float nl = max(dot(n, l), 0.0);
    if (nl <= 0.0) return vec3(0.0);
    vec3 h = normalize(l + v);
    float nv = max(dot(n, v), 1e-3);
    float nh = max(dot(n, h), 0.0);
    float vh = max(dot(h, v), 0.0);
    vec3 F = m.f0 + (1.0 - m.f0) * pow(1.0 - vh, 5.0);
    float a = max(m.rough * m.rough, 0.0025);
    vec3 spec;
    if (m.aniso > 0.01) {
        vec3 T = vec3(0.0, 0.0, 1.0) - n * n.z;
        float tl = length(T);
        T = (tl > 1e-3) ? (T / tl) : vec3(1.0, 0.0, 0.0);
        vec3 B = cross(n, T);
        float at = max(a * (1.0 + m.aniso), 0.0025);
        float ab = max(a * (1.0 - m.aniso), 0.0025);
        float D = gunDGGXAniso(at, ab, dot(h, T), dot(h, B), nh);
        float V = gunVSmitAniso(at, ab, dot(v, T), dot(v, B), dot(l, T), dot(l, B), nv, nl);
        spec = F * D * V;
    } else {
        float d = nh * nh * (a * a - 1.0) + 1.0;
        float D = (a * a) / (PI * d * d);
        float k = (m.rough + 1.0) * (m.rough + 1.0) / 8.0;
        float G = (nv / (nv * (1.0 - k) + k)) * (nl / (nl * (1.0 - k) + k));
        spec = F * D * G / (4.0 * nv * nl + 1e-4);
    }
    vec3 diff = m.albedo * (1.0 - m.metal) / PI;
    return (diff + spec) * nl;
}

/** 一盏点光对表面的贡献。 */
vec3 gunPointLight(vec3 p, vec3 n, vec3 v, GunMat m, vec3 lp, vec3 lc, float power) {
    vec3 toL = lp - p;
    float d2 = dot(toL, toL);
    float d = sqrt(max(d2, 1e-4));
    return gunBRDF(n, v, toL / d, m) * lc * power / (d2 + 0.6);
}

/** 全部光照（不含追踪反射）。 */
vec3 gunLighting(vec3 p, vec3 n, vec3 v, GunMat m, float ao) {
    vec3 col = vec3(0.0);
    // 主光：远处的恒星
    col += gunBRDF(n, v, KEY_DIR, m) * KEY_COL * 3.8;
    // 补光：上方的星云
    float wrap = gunSat(dot(n, FILL_DIR) * 0.5 + 0.5);
    col += m.albedo * (1.0 - m.metal * 0.65) * FILL_COL * wrap * wrap * 0.70 * ao;
    // 环境底色
    col += m.albedo * vec3(0.045, 0.055, 0.085) * ao;
    // 炮自己的两盏灯：反应堆 + 炮口电荷
    // （v2 教训：炮口电荷光 46*arrive²/(d²+0.6) 在特写机位会把近炮口全部表面
    //   洗成一片橙白 —— 几何全被冲平。18/(d²+0.6) 保住「充能池」的亮又留得住形体）
    float arrive = gunSat((gCharge - 0.45) * 2.0);
    col += gunPointLight(p, n, v, m, vec3(0.0, 0.0, 5.20 + gRecoil),
                         mix(ARC, ARC_HOT, gCharge * 0.6), 6.0 + 30.0 * gCharge);
    col += gunPointLight(p, n, v, m, vec3(0.0, 0.0, GUN_MUZZLE_Z + gRecoil),
                         mix(ARC, ARC_HOT, 0.4), 18.0 * arrive * arrive);
    if (gFired >= 0.0) {
        col += gunPointLight(p, n, v, m, vec3(0.0, 0.0, GUN_MUZZLE_Z + gRecoil),
                             vec3(1.0, 0.95, 0.90), 2600.0 * gFlashL);
    }
    // 菲涅尔边缘光
    float fres = pow(1.0 - gunSat(dot(n, v)), 4.0);
    col += ARC * fres * (0.06 + 0.22 * gCharge) * ao;
    return col * mix(0.45, 1.0, ao) + m.emit;
}

/** 一个命中点的最终颜色。 */
vec3 gunShade(vec3 p, vec3 rd, float mat) {
    vec3 n = gunNormal(p);
    vec3 lp = vec3(p.x, p.y, p.z - gRecoil);
    GunMat m = gunMaterial(lp, n, mat);
    vec3 v = -rd;
    float ao = gunOcclusion(p, n);
    return gunLighting(p, n, v, m, ao);
}

// ---------------------------------------------------------------- 炮自己的光

/** 射线到点的距离（t 为射线参数）。 */
float gunRayPointDist(vec3 ro, vec3 rd, vec3 pt, out float t) {
    vec3 v = pt - ro;
    t = dot(v, rd);
    if (t < 0.0) t = 0.0;
    return length(v - rd * t);
}

/** 射线到 z 轴线段（a→b）的距离。 */
float gunRaySegDist(vec3 ro, vec3 rd, vec3 a, vec3 b, out float tRay) {
    vec3 dir = b - a;
    float len2 = dot(dir, dir);
    if (len2 < 1e-6) return gunRayPointDist(ro, rd, a, tRay);
    vec3 v = ro - a;
    float t = -dot(v, rd);
    tRay = max(t, 0.0);
    vec3 closest = ro + rd * t;
    float s = dot(closest - a, dir) / len2;
    s = clamp(s, 0.0, 1.0);
    vec3 q = a + dir * s;
    float td;
    return gunRayPointDist(ro, rd, q, td);
}

/** 炮口电荷点：爪尖之间那颗越聚越亮的弧光球。 */
vec3 gunChargePoint(vec3 rd, float tLimit) {
    float amt = gunSat((gCharge - 0.42) * 2.0);
    if (amt <= 0.001 || gFired >= 0.0) return vec3(0.0);
    vec3 c = vec3(0.0, 0.0, GUN_MUZZLE_Z + gRecoil) - CamPos;
    float t = dot(c, rd);
    if (t <= 0.0 || t > tLimit + 0.4) return vec3(0.0);
    float d = length(c - rd * t);
    float r = max(gPix * t, 0.0025);
    float core = exp(-gunSq(d / (r * 1.3)));
    // 晕：短程（1/d²）但有硬性的作用半径，免得把整幅画面糊成雾
    float halo = 0.05 / (1.0 + gunSq(d / (r * 6.0))) * exp(-d * 0.55);
    return (ARC_HOT * core * 2.6 + ARC * halo * 1.8) * amt;
}

/** 充能末段的螺旋汇入光尘：26 颗沿轴旋转、随充能向聚焦爪收拢的小亮点。 */
vec3 gunInflow(vec3 rd, float tLimit) {
    float amt = gunSat((gCharge - 0.45) * 2.0);
    if (amt <= 0.001 || gFired >= 0.0) return vec3(0.0);
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 26; i++) {
        float fi = float(i);
        float h = gunHash11(fi * 1.37 + 3.1);
        float h2 = gunHash11(fi * 2.11 + 7.7);
        float ang = fi * (TAU / 26.0) + gTime * (1.5 + h * 0.8);
        float rad = mix(3.6, 0.55, gCharge) * (0.72 + 0.28 * h2);
        float zz = mix(-2.0, -16.0, gunSat(gCharge * 0.85 + 0.15 * h))
                 + sin(gTime * (2.0 + h * 2.0) + fi) * 0.4;
        vec3 pt = vec3(cos(ang) * rad, sin(ang) * rad * 0.92, zz);
        vec3 toP = pt - CamPos;
        float t = dot(toP, rd);
        if (t <= 0.0 || t > tLimit) continue;
        float d2v = max(dot(toP, toP) - t * t, 0.0);
        float r = max(gPix * t, 0.0022) * 1.2;
        acc += ARC * (exp(-d2v / (r * r)) * 0.9
                    + 0.018 / (1.0 + d2v / (r * r * 30.0))) * (0.5 + 0.9 * h);
    }
    return acc * amt;
}

/** 开火闪光：炮口炸开的白团 + 六道尖刺 + 镜头横纹 + 扩散的冲击环。 */
vec3 gunFlash(vec3 rd, float tLimit) {
    if (gFired < 0.0 || gFired > 0.8) return vec3(0.0);
    vec3 c = vec3(0.0, 0.0, GUN_MUZZLE_Z - 0.4 + gRecoil) - CamPos;
    float dist = length(c);
    float t = dot(c, rd);
    if (t <= 0.0) return vec3(0.0);
    float d = length(c - rd * t);
    float lateral = d * dist;
    float hard = exp(-gFired * 22.0);
    // soft 从 exp(-7f) 收紧到 exp(-16f)：0.15s（3 tick 后）时 35%→9%，
    // 否则 burst 的宽半径项把整幅画面垫成一片橙白（M3 全帧过曝的元凶）
    float soft = exp(-gFired * 16.0);
    float burst = exp(-lateral / (0.55 + gFired * 5.0)) * 16.0 * soft
                + exp(-lateral / 7.0) * 3.5 * hard;
    // 六道尖刺
    vec3 off = rd - (c / dist) * dot(rd, c / dist);
    float ang = atan(dot(off, CamUp), dot(off, CamRight));
    float spikes = pow(abs(cos(ang * 3.0 + 0.4)), 60.0) * exp(-d / (0.35 + gFired * 1.8)) * 7.0 * soft;
    // 镜头横纹（水平拉丝，随时间展开）
    float vcoord = dot(off, CamUp) * dist;
    float streak = exp(-gunSq(vcoord / (0.10 + gFired * 1.4))) * exp(-d * 0.5) * 4.0 * soft;
    // 冲击环
    float ring = exp(-gunSq((dist - (1.2 + gFired * 75.0)) / (0.7 + gFired * 8.0))) * 3.0 * soft;
    vec3 col = vec3(1.0, 0.96, 0.93) * (burst + spikes + streak) + ARC * ring;
    return col;
}

/** 出膛弹道：自炮口沿 -Z 的一束白热细光（橙鞘）。 */
vec3 gunBeam(vec3 rd, float tLimit) {
    if (gFired < 0.0) return vec3(0.0);
    float reach = 220.0 * gunSat(gFired * 18.0);
    vec3 a = vec3(0.0, 0.0, GUN_MUZZLE_Z + gRecoil);
    vec3 b = vec3(0.0, 0.0, GUN_MUZZLE_Z + gRecoil - reach);
    float t;
    float d = gunRaySegDist(CamPos, rd, a, b, t);
    if (t > tLimit) return vec3(0.0);
    float w = max(gPix * t, 0.02);
    float core = gunSat(1.0 - d / w);
    float glow = exp(-d / (w * 3.0));
    float fade = gunSat(1.0 - gFired * 1.4);
    return (vec3(1.0, 0.97, 0.95) * core * 2.2 + vec3(1.0, 0.52, 0.18) * glow * 1.6) * fade;
}

// ---------------------------------------------------------------- main

void main() {
    gTime = GameTime;
    gCharge = gunSat(Charge);
    gFired = Fired;
    gPix = max(PixelSize, 0.0001);
    gRecoil = (gFired >= 0.0) ? 1.35 * (1.0 - exp(-gFired * 14.0)) * exp(-gFired * 0.80) : 0.0;
    gFlash = (gFired >= 0.0) ? exp(-gFired * 26.0) : 0.0;
    gFlashL = (gFired >= 0.0) ? exp(-gFired * 40.0) : 0.0;
    gTail = gunSat((gCharge - 0.80) * 5.0);
    gPlate = (gFired >= 0.0) ? 0.9 * (1.0 - exp(-gFired * 1.6)) : 0.0;

    vec2 ndc = vUV;
    vec2 screen = vec2(ndc.x * Aspect, ndc.y);
    vec3 rd = normalize(CamForward + (CamRight * screen.x + CamUp * screen.y) * TanHalf);

    vec2 hit = gunMarch(CamPos, rd, 1e9);
    float tHit = (hit.x > 0.0) ? hit.x : 1e9;

    vec3 col = vec3(0.0);
    float cover = 0.0;
    if (hit.x > 0.0) {
        col = gunShade(CamPos + rd * hit.x, rd, hit.y);
        cover = 1.0;
    }

    // 炮自己的光（画在炮体之前）
    vec3 light = gunChargePoint(rd, tHit) + gunInflow(rd, tHit)
               + gunFlash(rd, tHit) + gunBeam(rd, tHit);
    col += light;

    col = 1.0 - exp(-col * 1.10);
    col = pow(max(col, vec3(0.0)), vec3(1.0 / 2.2));
    float alpha = gunSat(cover * Alpha + dot(light, vec3(0.30, 0.45, 0.25)) * 0.8);
    fragColor = vec4(col * Alpha, alpha);
}
