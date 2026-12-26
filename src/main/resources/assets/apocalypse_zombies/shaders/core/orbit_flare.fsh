#version 150

// 轨道炮光斑 v5.2 —— 移植参考包 star_beam.fsh 的「天空闪光」与「落点热斑」两层。
//
// 参考包是全屏深度重建，所有粗细都以屏幕像素为单位（1.2 + 3.5g 像素的核、0.8 像素粗的十字臂、
// 屏高 3%~33% 的臂长）。我们不做深度副本（Embeddium 下 FBO 风险高），改由 Java 画一张
// 面向相机的 quad，并把「这个距离上一屏幕像素等于多少世界格」作为 Pix 传进来 —— 片元里
// 把 UV 换算成像素坐标，就能沿用参考包那套以像素计的系数：远处不会糊成一团，近处不会细到看不见。
//
// 叠加绘制（SRC_ALPHA, ONE）：颜色直接相加，alpha 只做强度门。

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;

uniform float Half;      // quad 半边长（世界格）
uniform float Pix;       // 该距离上一屏幕像素对应的世界格数
uniform vec3 Core;       // 白热芯色
uniform vec3 Tint;       // 染色（协议色 / 绯色）
uniform float Strength;  // 总强度 0..1+
uniform float CorePx;    // 白热芯半径（像素）
uniform float ArmPx;     // 十字臂长（像素，<=0 不画十字）
uniform float ThinPx;    // 十字臂粗（像素）
uniform float HaloPx;    // 外光晕半径（像素）
uniform float Diagonal;  // 45° 斜叉强度 0..1
uniform float GameTime;  // 秒

in vec2 texCoord0;
in vec4 vertexColor;
out vec4 fragColor;

float sqr(float x) {
    return x * x;
}

void main() {
    // quad 中心 = 光斑中心，单位是屏幕像素
    float halfPx = Half / max(Pix, 1e-5);
    vec2 d = (texCoord0 * 2.0 - 1.0) * halfPx;
    float r = length(d);

    float core = exp(-dot(d, d) / sqr(max(CorePx, 0.35)));
    // —— 多瓣点扩散函数（照抄参考包 star_beam 的 pow(c,1400)*1.1 + pow(c,160)*0.45 +
    //    pow(c,22)*0.16 + pow(c,4)*0.05）：同一个衰减量取四个幂次叠加，于是光斑不是
    //    「一个高斯球」而是「针尖硬芯 + 一层中晕 + 一大片薄雾」。单瓣的老写法一拉近
    //    就糊成一块圆斑，远看又淡得几乎看不见 —— 参考包的星之所以像星，靠的就是这四个瓣。
    //    （1400 次那一瓣和 CorePx 的高斯重复，这里不重复画。）
    float skirt = clamp(1.0 - r / max(HaloPx * 2.2, 1.0), 0.0, 1.0);
    float lobes = pow(skirt, 160.0) * 0.5 + pow(skirt, 22.0) * 0.18 + pow(skirt, 4.0) * 0.06;
    float halo = exp(-r / max(HaloPx, 0.5)) + lobes;

    float cross = 0.0;
    float diag = 0.0;
    if (ArmPx > 0.05) {
        float thin = max(ThinPx, 0.35);
        cross = exp(-abs(d.y) / thin) * exp(-abs(d.x) / ArmPx)
                + exp(-abs(d.x) / thin) * exp(-abs(d.y) / ArmPx);
        vec2 q = mat2(0.7071, 0.7071, -0.7071, 0.7071) * d;
        diag = exp(-abs(q.y) / (thin * 0.75)) * exp(-abs(q.x) / (ArmPx * 0.35))
                + exp(-abs(q.x) / (thin * 0.75)) * exp(-abs(q.y) / (ArmPx * 0.35));
    }

    vec3 c = Core * core * 5.0
            + Tint * (cross * 2.4 + diag * Diagonal * 1.1 + halo * 0.7)
            + Core * halo * 0.25;

    // 收肩（参考包那套 tone response 的简化）：加色叠加一亮就整片糊成白雾，
    // 这里让超出 1.2 的部分往「染色」走而不是往「白」走 —— 白芯留在中心，
    // 外面的裙摆仍然是协议色，读起来才是一颗有颜色的星而不是一块白斑。
    float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float over = clamp(luma - 1.2, 0.0, 2.0);
    c = mix(c, Tint * min(luma, 3.0), over * 0.45);

    float a = Strength * clamp(core * 1.6 + cross * 1.2 + diag * 0.8 * Diagonal + halo * 0.55, 0.0, 1.0);
    // 顶点色留给 Java 做整体调暗/调色，不改变形状
    fragColor = vec4(max(c, vec3(0.0)) * vertexColor.rgb, clamp(a, 0.0, 1.0) * vertexColor.a);
}
