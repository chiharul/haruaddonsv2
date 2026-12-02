/*
 * haruaddon ClickGUI - native C core.
 *
 * A C port of OpenSunstead's ClickGUI (src/Modules/Visual/ClickGUI.cpp,
 * MIT License, Copyright (c) 2026 WinterDev): the "Panel" layout and the
 * floating "Columns" layout, with their open/close animation, eased hover,
 * spring dropdowns, live search with per-glyph reveal, pins, column drag /
 * fold / pan, module flyouts and the themed gradient sheet.
 *
 * Per frame the Java host (hauraddon.gui.ClickGui) passes an input block and
 * a serialised model (categories -> modules -> settings, plus the style rows)
 * and gets back:
 *   - a draw list: physical-pixel FILL / GRADV quads, positioned TEXT runs and
 *     CLIP push/pop, all in the logical (pre-zoom) GUI space,
 *   - an action list (module toggles, setting writes, keybinds, style reset),
 *   - a header: UI transform (zoom / pivot / slide), backdrop dim, blur, close.
 * Every shape (rounded rects, gradients, circles, glow, shadows, the diagonal
 * theme sheet) is rasterised here; Java only measures and draws glyphs.
 */
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#ifdef _WIN32
#define EXPORT __declspec(dllexport)
#else
#define EXPORT __attribute__((visibility("default")))
#endif

#define CG_VERSION 4

/* ======================================================================== */
/* Output                                                                   */
/* ======================================================================== */
enum { OP_FILL = 1, OP_GRADV = 2, OP_TEXT = 3, OP_CLIP = 4, OP_UNCLIP = 5 };
enum { ACT_TOGGLE = 1, ACT_BOOL = 2, ACT_ENUM = 3, ACT_INT = 4, ACT_TEXT = 5, ACT_KEY = 6, ACT_STYLE_RESET = 7 };
enum { ST_BOOL = 1, ST_INT = 2, ST_ENUM = 3, ST_TEXT = 4, ST_HEADER = 5 };
enum { EV_KEY = 1, EV_CHAR = 2 };
#define K_ESC 41        /* SDL scancodes (26.3+) */
#define K_ENTER 40
#define K_BACKSPACE 42
#define K_KP_ENTER 88

#define CMD_CAP (1 << 21)
static int32_t g_cmd[CMD_CAP];
static int g_ncmd;
#define STR_CAP (1 << 19)
static char g_str[STR_CAP];
static int g_nstr;
#define ACT_CAP 4000
static int32_t g_act[ACT_CAP];
static int g_nact;
#define ACTSTR_CAP (1 << 15)
static char g_actstr[ACTSTR_CAP];
static int g_nactstr;
static int32_t g_hdr[16];

typedef union { float f; int32_t i; } FI;
static int32_t fbits(float f) { FI u; u.f = f; return u.i; }
static float bitsf(int32_t i) { FI u; u.i = i; return u.f; }

typedef float (*MeasureFn)(int bold, const char* s, int len);
static MeasureFn g_measure = 0;

/* ======================================================================== */
/* Helpers                                                                  */
/* ======================================================================== */
typedef struct { const char* p; int n; } Str;
static Str L(const char* s) { Str r; r.p = s; r.n = (int) strlen(s); return r; }

static float clampf(float v, float lo, float hi) { return v < lo ? lo : (v > hi ? hi : v); }
static float clamp01(float v) { return clampf(v, 0.f, 1.f); }
static float minf(float a, float b) { return a < b ? a : b; }
static float maxf(float a, float b) { return a > b ? a : b; }
static float lerpf(float a, float b, float t) { return a + (b - a) * t; }
static int iround(float v) { return (int) floorf(v + 0.5f); }

static float easeOutCubic(float t) { t = clamp01(t); float u = 1.f - t; return 1.f - u * u * u; }
static float easeOutBack(float t) {
    if (t <= 0.f) return 0.f;
    if (t >= 1.f) return 1.f;
    const float c1 = 1.70158f, c3 = c1 + 1.f;
    float u = t - 1.f;
    return 1.f + c3 * u * u * u + c1 * u * u;
}

static uint64_t fnv(const char* p, int n) {
    uint64_t h = 1469598103934665603ULL;
    for (int i = 0; i < n; i++) { h ^= (unsigned char) p[i]; h *= 1099511628211ULL; }
    return h;
}
static uint64_t hk(const char* tag, uint64_t h) {
    uint64_t t = fnv(tag, (int) strlen(tag));
    return (t * 0x9E3779B97F4A7C15ULL) ^ (h + 0x632BE59BD9B4E019ULL + (t << 6) + (t >> 2));
}
static uint64_t hki(const char* tag, uint64_t h, int i) { return hk(tag, h * 31ULL + (uint64_t) (i + 1) * 0xBF58476D1CE4E5B9ULL); }

static int mixc(int a, int b, float t) {
    t = clamp01(t);
    int r = (int) (((a >> 16) & 255) + ((((b >> 16) & 255) - ((a >> 16) & 255)) * t));
    int g = (int) (((a >> 8) & 255) + ((((b >> 8) & 255) - ((a >> 8) & 255)) * t));
    int bl = (int) ((a & 255) + (((b & 255) - (a & 255)) * t));
    return (r << 16) | (g << 8) | bl;
}
static int rgbf(float r, float g, float b) {
    return ((int) (clamp01(r) * 255.f + .5f) << 16) | ((int) (clamp01(g) * 255.f + .5f) << 8) | (int) (clamp01(b) * 255.f + .5f);
}
static int lower(int c) { return c >= 'A' && c <= 'Z' ? c + 32 : c; }
static int icontains(Str hay, Str needle) {
    if (needle.n == 0) return 1;
    for (int i = 0; i + needle.n <= hay.n; i++) {
        int ok = 1;
        for (int j = 0; j < needle.n && ok; j++) ok = lower((unsigned char) hay.p[i + j]) == lower((unsigned char) needle.p[j]);
        if (ok) return 1;
    }
    return 0;
}
static int icmp(Str a, Str b) {
    int n = a.n < b.n ? a.n : b.n;
    for (int i = 0; i < n; i++) {
        int x = lower((unsigned char) a.p[i]), y = lower((unsigned char) b.p[i]);
        if (x != y) return x - y;
    }
    return a.n - b.n;
}
static int scmp(Str a, Str b) {
    int n = a.n < b.n ? a.n : b.n;
    int c = memcmp(a.p, b.p, (size_t) n);
    return c ? c : a.n - b.n;
}
static int u8len(unsigned char c) { return c < 0x80 ? 1 : (c >> 5) == 6 ? 2 : (c >> 4) == 14 ? 3 : (c >> 3) == 30 ? 4 : 1; }
static int u8count(const char* p, int n) { int k = 0; for (int i = 0; i < n; i += u8len((unsigned char) p[i])) k++; return k; }
static int u8back(const char* p, int n) {   /* length after removing the last code point */
    if (n <= 0) return 0;
    int i = n - 1;
    while (i > 0 && ((unsigned char) p[i] & 0xC0) == 0x80) i--;
    return i;
}
static int u8put(char* out, int cp) {
    if (cp < 0x80) { out[0] = (char) cp; return 1; }
    if (cp < 0x800) { out[0] = (char) (0xC0 | (cp >> 6)); out[1] = (char) (0x80 | (cp & 63)); return 2; }
    if (cp < 0x10000) { out[0] = (char) (0xE0 | (cp >> 12)); out[1] = (char) (0x80 | ((cp >> 6) & 63)); out[2] = (char) (0x80 | (cp & 63)); return 3; }
    out[0] = (char) (0xF0 | (cp >> 18)); out[1] = (char) (0x80 | ((cp >> 12) & 63));
    out[2] = (char) (0x80 | ((cp >> 6) & 63)); out[3] = (char) (0x80 | (cp & 63)); return 4;
}

/* ======================================================================== */
/* Hash maps (state that outlives a frame)                                  */
/* ======================================================================== */
#define MAP_CAP 16384
typedef struct {
    float cAnim, colAnim, enableAnim, pinShow, pinAnim, searchAnim;
    int expanded, pinned;
} ModState;
typedef struct {
    int enumExtended;
    float enumSlide, enumSelAnim, boolScale, sliderEase;
} SetState;

static uint64_t g_hk[MAP_CAP]; static float g_hv[MAP_CAP]; static char g_hu[MAP_CAP];
static uint64_t g_mk[MAP_CAP]; static ModState g_mv[MAP_CAP]; static char g_mu[MAP_CAP];
static uint64_t g_sk[MAP_CAP]; static SetState g_sv[MAP_CAP]; static char g_su[MAP_CAP];
static uint64_t g_wk[MAP_CAP]; static float g_wv[MAP_CAP]; static char g_wu[MAP_CAP]; static int g_wn;

static int slot(uint64_t* keys, char* used, uint64_t k, int* fresh) {
    uint32_t i = (uint32_t) (k ^ (k >> 29) ^ (k >> 47)) & (MAP_CAP - 1);
    for (int probe = 0; probe < MAP_CAP; probe++) {
        if (!used[i]) { used[i] = 1; keys[i] = k; *fresh = 1; return (int) i; }
        if (keys[i] == k) { *fresh = 0; return (int) i; }
        i = (i + 1) & (MAP_CAP - 1);
    }
    *fresh = 0; return 0;
}
static ModState* modState(uint64_t k) {
    int fresh; int i = slot(g_mk, g_mu, k, &fresh);
    if (fresh) { memset(&g_mv[i], 0, sizeof(ModState)); g_mv[i].enableAnim = NAN; g_mv[i].searchAnim = 1.f; }
    return &g_mv[i];
}
static SetState* setState(uint64_t k) {
    int fresh; int i = slot(g_sk, g_su, k, &fresh);
    if (fresh) { memset(&g_sv[i], 0, sizeof(SetState)); g_sv[i].enumSelAnim = NAN; g_sv[i].boolScale = NAN; g_sv[i].sliderEase = NAN; }
    return &g_sv[i];
}

/* ======================================================================== */
/* Frame inputs, style and model                                            */
/* ======================================================================== */
static float SW, SH, GS, DT, RMX, RMY;
static int64_t NOW;
static int ST_THEME, ST_FONT, ST_BOLD, ST_EASE, ST_BLUR, ST_DIM, ST_OPACITY, ST_ROUND, ST_ROWH,
           ST_UISCALE, ST_GLOW, ST_SHADOW, ST_SHADOWK, ST_CSPEED, ST_TSHADOW, ST_LAYOUT, ST_COLSTYLE, ST_ANIM;

typedef struct { Str name; int firstMod, modCount; } Cat;
typedef struct { Str name, keyName; int cat, enabled, keybind, firstSet, setCount; uint64_t h; } Mod;
typedef struct { int type, v, min, max, firstOpt, nopts, mod; Str name, str; uint64_t h; } Set;

#define MAX_CATS 24
#define MAX_MODS 1024
#define MAX_SETS 4096
#define MAX_OPTS 8192
#define MAX_COLROWS 256
static Cat g_cats[MAX_CATS]; static int g_ncats;
static Mod g_mods[MAX_MODS]; static int g_nmods;
static Set g_sets[MAX_SETS]; static int g_nsets;
static Str g_opts[MAX_OPTS]; static int g_nopts;
static int g_styleFirst, g_styleCount;
static Str g_version;

/* ======================================================================== */
/* Persistent UI state (the C++ g_* globals)                                */
/* ======================================================================== */
static float gOpen = 0.f;
static int   gClosing = 0;
static float gAlpha = 0.f;
static int   gPlaced = 0;
static float gPanelX, gPanelY;
static int   gDragging = 0;
static float gDragDX, gDragDY;
static int   gCategory = -1, gTab = 0;
static float gTabFade = 1.f, gScroll = 0.f, gScrollT = 0.f, gStyleBodyH = 0.f;
static uint64_t gSlider = 0;
static int   gStrEdit = -1;
static char  gEditBuf[1024]; static int gEditLen = 0;
static int   gBinding = -1;
static char  gSearch[256]; static int gSearchLen = 0;
static float gReveal[64]; static int gRevealN = 0;
static float gAnchorX = -1.f;
static int   gLastFont = -1, gLastBold = -1;

#define MAXC MAX_CATS
static float gColX[MAXC], gColY[MAXC], gColBody[MAXC], gColFoldAnim[MAXC];
static int   gColPlaced[MAXC], gColFolded[MAXC];
static float gColPanY = 0.f, gColPanYT = 0.f;
static int   gColDrag = -1;
static float gColDragDX, gColDragDY;
static uint64_t gOpenMod = 0, gClosingMod = 0;
static int   gColTab = 0;
static float gColTabFade = 1.f, gColTabScroll = 0.f, gColTabScrollT = 0.f;
static int   gTabCardPlaced = 0, gTabCardDrag = 0;
static float gStripDX = 0.f, gStripDY = 0.f, gStripPX, gStripPY, gStripBX, gStripBY, gStripLastX = -1e30f;
static int   gStripPress = 0, gStripMoved = 0, gStripTab = -1;
static float gTabCardX, gTabCardY, gTabCardDX, gTabCardDY;
static float gPillX = -1.f, gPillW = 0.f;
static float gColSSeen = -1.f; static int gColNSeen = -1;

/* per-frame */
static float S = .5f;
static float ga = 1.f;
static int   ACCENT;
static float MX, MY;
static int   MOUSEDOWN, CLICKL, CLICKR;
static float WHEEL;

/* palette */
#define K_PANEL    0x171A21
#define K_TEXT_HI  0xFFFFFF
#define K_TEXT_MID 0xB3B3B8
#define K_TEXT_LO  0x737378
#define INK        0xECEFF7
#define INK_MID    0x969EB0
#define INK_LO     0x666D7E
#define kSlab   0x0E0F13
#define kHead   0x22242A
#define kWell   0x0B0C10
#define kRow    0x17181E
#define kRowHi  0x262931
#define kRowLo  0x121318
#define kTxt    0xD6D9E0
#define kTxtDim 0x878F9E

/* ======================================================================== */
/* Themes (ColorUtils::getThemedColor)                                      */
/* ======================================================================== */
static const int PAL[][4] = {
    {0x3AE2C7,0x4895EF,0x8160F0,0x4895EF},{0xFFC454,0xFF7A30,0xE83A4E,0xFF7A30},
    {0x8CD6FF,0xE2F4FF,0x7EA2D0,0xB4E2FF},{0xFF2EA6,0xA83EFF,0x2EE2FF,0xA83EFF},
    {0x78F5A8,0x40E0D0,0x96FADC,0x40E0D0},{0x5E54D6,0x9E58D6,0xC46CC4,0x704CC4},
    {0xFFA8C8,0xFFD6E2,0xFAE2AA,0xFFBED2},{0xFF0000,0x00FF00,0x0000FF,0xFF0000},
    {0xFF6600,0xFFC400,0xE83A2C,0xFF6600},{0x3C96FF,0x50DCFF,0x345AC8,0x3C96FF},
    {0x787C8C,0xAAAEBE,0x5A5C69,0x787C8C},{0xFF7850,0xFF50A0,0x7850FF,0xFF7850},
    {0xFF96DC,0x96C8FF,0xC878FF,0xFF96DC},{0x3CB45A,0x78C850,0x287846,0x3CB45A},
    {0x00B4DC,0x0078C8,0x3CDCF0,0x00B4DC},{0x9650FF,0x643CC8,0xC88CFF,0x9650FF},
    {0xFFEC80,0xC6E95C,0x7CC778,0xFFEC80},{0xD98C4F,0xF1C17C,0xAC563E,0xD98C4F},
    {0x26407C,0x1A6585,0x132A5C,0x26407C},
};
#define NTHEMES ((int) (sizeof(PAL) / sizeof(PAL[0])))
#define SPECTRUM 7

static float colorSpeed(void) { return maxf(0.1f, ST_CSPEED / 10.f); }
static float themedPeriod(void) {
    return ST_THEME == SPECTRUM ? maxf(200.f, colorSpeed() * 1000.f) : maxf(200.f, 10000.f / colorSpeed());
}
static int hsv(float h) {
    h = h - floorf(h);
    float r = fabsf(h * 6.f - 3.f) - 1.f, g = 2.f - fabsf(h * 6.f - 2.f), b = 2.f - fabsf(h * 6.f - 4.f);
    return rgbf(r, g, b);
}
static int themedAt(double ms) {
    double period = themedPeriod();
    double ang = fmod(ms, period); if (ang < 0) ang += period;
    if (ST_THEME == SPECTRUM) return hsv((float) (ang / period));
    const int* p = PAL[ST_THEME];
    double seg = period / 4.0;
    int i = (int) (ang / seg);
    return mixc(p[i & 3], p[(i + 1) & 3], (float) (ang / seg - i));
}
static int themed(float index) { return themedAt((double) NOW + index); }

/* ======================================================================== */
/* Emission                                                                 */
/* ======================================================================== */
static uint32_t col(int rgb, float a) {
    int al = iround(clamp01(a * ga) * 255.f);
    return ((uint32_t) al << 24) | (uint32_t) (rgb & 0xFFFFFF);
}
/* Anti-aliasing: edge pixels are emitted as 1x1 fills whose alpha is scaled by
 * their analytic coverage (g_cov), like ImGui's AA fringe in OpenSunstead. */
static float g_cov = 1.f;
static uint32_t scaleA(uint32_t c, float k) {
    if (k >= 0.999f) return c;
    uint32_t a = (uint32_t) ((c >> 24) * (k < 0.f ? 0.f : k) + 0.5f);
    return (a << 24) | (c & 0xFFFFFFu);
}
static void emitFill(int x0, int y0, int x1, int y1, uint32_t c) {
    if (g_cov < 0.999f) c = scaleA(c, g_cov);
    if ((c >> 24) == 0 || x1 <= x0 || y1 <= y0 || g_ncmd + 6 > CMD_CAP) return;
    int32_t* o = g_cmd + g_ncmd; g_ncmd += 6;
    o[0] = OP_FILL; o[1] = x0; o[2] = y0; o[3] = x1; o[4] = y1; o[5] = (int32_t) c;
}
static void emitGrad(int x0, int y0, int x1, int y1, uint32_t top, uint32_t bot) {
    if (top == bot) { emitFill(x0, y0, x1, y1, top); return; }
    if (g_cov < 0.999f) { top = scaleA(top, g_cov); bot = scaleA(bot, g_cov); }
    if ((((top >> 24) | (bot >> 24)) == 0) || x1 <= x0 || y1 <= y0 || g_ncmd + 7 > CMD_CAP) return;
    int32_t* o = g_cmd + g_ncmd; g_ncmd += 7;
    o[0] = OP_GRADV; o[1] = x0; o[2] = y0; o[3] = x1; o[4] = y1; o[5] = (int32_t) top; o[6] = (int32_t) bot;
}

/* clip stack (logical space) */
static float g_clip[64][4]; static int g_nclip;
static int over(float x0, float y0, float x1, float y1) {
    if (MX < x0 || MY < y0 || MX > x1 || MY > y1) return 0;
    if (g_nclip == 0) return 1;
    float* c = g_clip[(g_nclip > 64 ? 64 : g_nclip) - 1];
    return MX >= c[0] && MY >= c[1] && MX <= c[2] && MY <= c[3];
}
static void pushClip(float x0, float y0, float x1, float y1) {
    if (g_nclip > 0) {
        float* p = g_clip[(g_nclip > 64 ? 64 : g_nclip) - 1];
        x0 = maxf(x0, p[0]); y0 = maxf(y0, p[1]); x1 = minf(x1, p[2]); y1 = minf(y1, p[3]);
    }
    if (x1 < x0) x1 = x0;
    if (y1 < y0) y1 = y0;
    if (g_nclip < 64) { float* c = g_clip[g_nclip]; c[0] = x0; c[1] = y0; c[2] = x1; c[3] = y1; }
    g_nclip++;
    if (g_ncmd + 5 <= CMD_CAP) {
        int32_t* o = g_cmd + g_ncmd; g_ncmd += 5;
        o[0] = OP_CLIP; o[1] = (int) floorf(x0); o[2] = (int) floorf(y0); o[3] = (int) ceilf(x1); o[4] = (int) ceilf(y1);
    }
}
static void popClip(void) {
    if (g_nclip > 0) g_nclip--;
    if (g_ncmd + 1 <= CMD_CAP) g_cmd[g_ncmd++] = OP_UNCLIP;
}

/* ======================================================================== */
/* Primitives (physical-pixel rasterisation)                                */
/* ======================================================================== */
static float px(void) { return maxf(1.f, GS); }
static float hair(void) { return 1.f / px(); }

/* Coverage of corner pixel (cx, cy) — counted from the outer corner — by a
 * quarter circle of radius r centred at (r, r). */
static float cornerCov(int r, int cx, int cy) {
    float dx = r - (cx + 0.5f), dy = r - (cy + 0.5f);
    if (dx < 0.f) dx = 0.f;
    if (dy < 0.f) dy = 0.f;
    return clamp01(r - sqrtf(dx * dx + dy * dy) + 0.5f);
}
/* First fully covered column of corner row i (also the solid inset). */
static int cornerSolid(int r, int i) {
    int c = 0;
    while (c < r && cornerCov(r, c, i) < 0.996f) c++;
    return c;
}
/* Kept for callers that only need a hard inset. */
static int cornerInset(int r, int i) { return cornerSolid(r, i); }

/* One anti-aliased row of a rounded shape: solid span plus coverage-weighted fringe. */
static int g_noAA = 0;   /* soft multi-layer effects (shadows, glows) skip the fringe */
static void aaRow(int X0, int X1, int Y, int r, int i, uint32_t c) {
    if (g_noAA) {
        int k = 0;
        while (k < r && cornerCov(r, k, i) < 0.5f) k++;
        if (X1 - k > X0 + k) emitFill(X0 + k, Y, X1 - k, Y + 1, c);
        return;
    }
    int solid = cornerSolid(r, i);
    if (X1 - solid > X0 + solid) emitFill(X0 + solid, Y, X1 - solid, Y + 1, c);
    float sv = g_cov;
    for (int k = 0; k < solid; k++) {
        float cv = cornerCov(r, k, i);
        if (cv <= 0.004f) continue;
        g_cov = sv * cv;
        emitFill(X0 + k, Y, X0 + k + 1, Y + 1, c);
        if (X1 - 1 - k > X0 + k) emitFill(X1 - 1 - k, Y, X1 - k, Y + 1, c);
    }
    g_cov = sv;
}

static void fillR(float x0, float y0, float x1, float y1, int rgb, float a, float round, int rt, int rb) {
    if (a <= 0.002f || x1 - x0 < 0.25f || y1 - y0 < 0.25f) return;
    uint32_t c = col(rgb, a);
    if ((c >> 24) == 0) return;
    float s = px();
    int X0 = iround(x0 * s), Y0 = iround(y0 * s), X1 = iround(x1 * s), Y1 = iround(y1 * s);
    int w = X1 - X0, h = Y1 - Y0;
    if (w <= 0 || h <= 0) return;
    int ri = iround(round * s); int mn = (w < h ? w : h) / 2; if (ri > mn) ri = mn;
    if (ri <= 0) { emitFill(X0, Y0, X1, Y1, c); return; }
    int top = rt ? Y0 + ri : Y0, bot = rb ? Y1 - ri : Y1;
    if (bot > top) emitFill(X0, top, X1, bot, c);
    for (int i = 0; i < ri; i++) {
        if (rt) aaRow(X0, X1, Y0 + i, ri, i, c);
        if (rb) aaRow(X0, X1, Y1 - 1 - i, ri, i, c);
    }
}
static void fill(float x0, float y0, float x1, float y1, int rgb, float a, float round) { fillR(x0, y0, x1, y1, rgb, a, round, 1, 1); }

static void stroke(float x0, float y0, float x1, float y1, int rgb, float a, float round) {
    if (a <= 0.002f) return;
    uint32_t c = col(rgb, a);
    if ((c >> 24) == 0) return;
    float s = px();
    int X0 = iround(x0 * s), Y0 = iround(y0 * s), X1 = iround(x1 * s), Y1 = iround(y1 * s);
    int w = X1 - X0, h = Y1 - Y0;
    if (w <= 1 || h <= 1) return;
    int ri = iround(round * s); int mn = (w < h ? w : h) / 2; if (ri > mn) ri = mn;
    emitFill(X0 + ri, Y0, X1 - ri, Y0 + 1, c);
    emitFill(X0 + ri, Y1 - 1, X1 - ri, Y1, c);
    emitFill(X0, Y0 + ri, X0 + 1, Y1 - ri, c);
    emitFill(X1 - 1, Y0 + ri, X1, Y1 - ri, c);
    float sv = g_cov;
    for (int i = 0; i < ri; i++)
        for (int k = 0; k < ri; k++) {
            float dx = ri - (k + 0.5f), dy = ri - (i + 0.5f);
            float d = sqrtf(dx * dx + dy * dy);
            float cv = clamp01(ri - d + 0.5f) - clamp01((ri - 1) - d + 0.5f);
            if (cv <= 0.004f) continue;
            g_cov = sv * cv;
            emitFill(X0 + k, Y0 + i, X0 + k + 1, Y0 + i + 1, c);
            emitFill(X1 - 1 - k, Y0 + i, X1 - k, Y0 + i + 1, c);
            emitFill(X0 + k, Y1 - 1 - i, X0 + k + 1, Y1 - i, c);
            emitFill(X1 - 1 - k, Y1 - 1 - i, X1 - k, Y1 - i, c);
        }
    g_cov = sv;
}

/* Vertical two-stop rounded gradient (with per-stop alpha). */
static void gradV(float x0, float y0, float x1, float y1, int ct, float at, int cb, float ab, float round, int rt, int rb) {
    if (maxf(at, ab) * ga <= 0.002f) return;
    float s = px();
    int X0 = iround(x0 * s), Y0 = iround(y0 * s), X1 = iround(x1 * s), Y1 = iround(y1 * s);
    int w = X1 - X0, h = Y1 - Y0;
    if (w <= 0 || h <= 0) return;
    int ri = iround(round * s); int mn = (w < h ? w : h) / 2; if (ri > mn) ri = mn;
#define GV(yy) col(mixc(ct, cb, ((yy) - Y0) / (float) h), lerpf(at, ab, ((yy) - Y0) / (float) h))
    int top = rt ? Y0 + ri : Y0, bot = rb ? Y1 - ri : Y1;
    if (bot > top) emitGrad(X0, top, X1, bot, GV((float) top), GV((float) bot));
    for (int i = 0; i < ri; i++) {
        if (rt) aaRow(X0, X1, Y0 + i, ri, i, GV(Y0 + i + 0.5f));
        if (rb) aaRow(X0, X1, Y1 - 1 - i, ri, i, GV(Y1 - i - 0.5f));
    }
#undef GV
}

/* Horizontal two-stop rounded gradient. */
static void gradH(float x0, float y0, float x1, float y1, int left, int right, float a, float round) {
    if (a * ga <= 0.004f) return;
    float s = px();
    int X0 = iround(x0 * s), Y0 = iround(y0 * s), X1 = iround(x1 * s), Y1 = iround(y1 * s);
    int w = X1 - X0, h = Y1 - Y0;
    if (w <= 0 || h <= 0) return;
    int ri = iround(round * s); int mn = (w < h ? w : h) / 2; if (ri > mn) ri = mn;
    int step = iround(s / 2.f); if (step < 1) step = 1;
    float sv = g_cov;
    for (int i = 0; i < w;) {
        int cw = (i < ri || i >= w - ri) ? 1 : step;
        if (cw > w - i) cw = w - i;
        int c = i + cw / 2;
        uint32_t cc = col(mixc(left, right, w <= 1 ? 0.f : (float) c / (w - 1)), a);
        int k = c < ri ? c : (c >= w - ri ? w - 1 - c : -1);
        if (k < 0) emitFill(X0 + i, Y0, X0 + i + cw, Y1, cc);
        else {
            int dy = cornerSolid(ri, k);
            emitFill(X0 + i, Y0 + dy, X0 + i + cw, Y1 - dy, cc);
            for (int j = 0; j < dy; j++) {
                float cv = cornerCov(ri, k, j);
                if (cv <= 0.004f) continue;
                g_cov = sv * cv;
                emitFill(X0 + i, Y0 + j, X0 + i + 1, Y0 + j + 1, cc);
                emitFill(X0 + i, Y1 - 1 - j, X0 + i + 1, Y1 - j, cc);
            }
            g_cov = sv;
        }
        i += cw;
    }
}

/* Rounded-rect strip walker: calls fn(stripX0, stripX1, yTop, yBot) in physical px.
 * Corner columns are 1px wide; their partly covered pixels are passed as 1x1
 * strips with g_cov set to the coverage. */
typedef void (*StripFn)(void* ud, int sx0, int sx1, int yt, int yb);
static void strips(float x0, float y0, float x1, float y1, float round, int rt, int rb, int step, StripFn fn, void* ud) {
    float s = px();
    int X0 = iround(x0 * s), Y0 = iround(y0 * s), X1 = iround(x1 * s), Y1 = iround(y1 * s);
    int w = X1 - X0, h = Y1 - Y0;
    if (w <= 0 || h <= 0) return;
    int ri = iround(round * s); int mn = (w < h ? w : h) / 2; if (ri > mn) ri = mn;
    if (step < 1) step = 1;
    float sv = g_cov;
    for (int i = 0; i < w;) {
        int cw = step;
        if (ri > 0 && (i < ri || i >= w - ri)) cw = 1;   /* exact corners */
        if (cw > w - i) cw = w - i;
        int c = i + cw / 2;
        int k = (ri > 0 && c < ri) ? c : ((ri > 0 && c >= w - ri) ? w - 1 - c : -1);
        int dy = k >= 0 ? cornerSolid(ri, k) : 0;
        int yt = Y0 + (rt ? dy : 0), yb = Y1 - (rb ? dy : 0);
        if (yb > yt) fn(ud, X0 + i, X0 + i + cw, yt, yb);
        for (int j = 0; j < dy; j++) {
            float cv = cornerCov(ri, k, j);
            if (cv <= 0.004f) continue;
            g_cov = sv * cv;
            if (rt) fn(ud, X0 + i, X0 + i + 1, Y0 + j, Y0 + j + 1);
            if (rb) fn(ud, X0 + i, X0 + i + 1, Y1 - 1 - j, Y1 - j);
            g_cov = sv;
        }
        i += cw;
    }
}

/* shadeDiag: a top-left -> bottom-right linear two-colour gradient. */
typedef struct { float x0, y0, dx, dy, len2; int c0, c1; float a0, a1; } DiagUD;
static void diagStrip(void* u, int sx0, int sx1, int yt, int yb) {
    DiagUD* d = (DiagUD*) u;
    float s = px();
    float x = (sx0 + sx1) * 0.5f / s;
    float t0 = clamp01(((x - d->x0) * d->dx + (yt / s - d->y0) * d->dy) / d->len2);
    float t1 = clamp01(((x - d->x0) * d->dx + (yb / s - d->y0) * d->dy) / d->len2);
    emitGrad(sx0, yt, sx1, yb, col(mixc(d->c0, d->c1, t0), lerpf(d->a0, d->a1, t0)),
             col(mixc(d->c0, d->c1, t1), lerpf(d->a0, d->a1, t1)));
}
static void shadeDiag(float x0, float y0, float x1, float y1, int c0, float a0, int c1, float a1, float round, int rt, int rb) {
    if (x1 - x0 < 0.5f || y1 - y0 < 0.5f) return;
    if (a0 <= 0.002f && a1 <= 0.002f) return;
    DiagUD d; d.x0 = x0; d.y0 = y0; d.dx = x1 - x0; d.dy = y1 - y0;
    d.len2 = maxf(1e-3f, d.dx * d.dx + d.dy * d.dy); d.c0 = c0; d.c1 = c1; d.a0 = a0; d.a1 = a1;
    int step = (int) (px() * 2.f); if (step < 2) step = 2;
    strips(x0, y0, x1, y1, round, rt, rb, step, diagStrip, &d);
}

/* shadeThemedSheet: the diagonal palette sheet with drift and sheen. */
typedef struct {
    float rx0, ry0, rdx, rdy, rlen2, sx0, sy0, sdx, sdy, slen2, edge, drift, sheenP, sA;
    double slowMs, span; int fullWash;
} SheetUD;
static int samplePal(SheetUD* d, float t) { t -= floorf(t); return themedAt(d->slowMs + t * d->span); }
static uint32_t sheetColor(SheetUD* d, float x, float y) {
    float rt = clamp01(((x - d->rx0) * d->rdx + (y - d->ry0) * d->rdy) / d->rlen2);
    float st = clamp01(((x - d->sx0) * d->sdx + (y - d->sy0) * d->sdy) / d->slen2);
    float k = clamp01((d->edge - rt) / 0.15f);
    if (k <= 0.f) return 0;
    float u = st * 2.f;
    int cA = samplePal(d, u + d->drift);
    int cB = samplePal(d, u - d->drift * 0.8f + 0.37f);
    float wv = 0.5f - 0.5f * cosf(6.2831853f * (st * 1.5f - d->drift * 1.7f));
    int cc = mixc(cA, cB, 0.20f + 0.50f * wv);
    const float sheenW = 0.10f;
    float s01 = clamp01(1.f - fabsf(st - d->sheenP) / sheenW);
    float boost = s01 * s01 * (d->fullWash ? 0.60f : 0.45f);
    float s02 = clamp01(1.f - fabsf(st - (1.f - d->sheenP)) / (sheenW * 2.4f));
    float lift = boost + s02 * s02 * 0.22f * 0.5f;
    int r = (cc >> 16) & 255, g = (cc >> 8) & 255, b = cc & 255;
    r = (int) (r + (255 - r) * lift); g = (int) (g + (255 - g) * lift); b = (int) (b + (255 - b) * lift);
    float al = (d->fullWash ? 1.f : minf(1.f, 0.88f - 0.26f * st)) * d->sA * k;
    return col((r << 16) | (g << 8) | b, al);
}
static void sheetStrip(void* u, int sx0, int sx1, int yt, int yb) {
    SheetUD* d = (SheetUD*) u;
    float s = px();
    float x = (sx0 + sx1) * 0.5f / s;
    int segs = (yb - yt) > (int) (24 * s) ? 2 : 1;
    for (int k = 0; k < segs; k++) {
        int a0 = yt + (yb - yt) * k / segs, a1 = yt + (yb - yt) * (k + 1) / segs;
        emitGrad(sx0, a0, sx1, a1, sheetColor(d, x, a0 / s), sheetColor(d, x, a1 / s));
    }
}
static void themedSheet(float x0, float y0, float x1, float y1, float sp0, float sp1, float sp2, float sp3,
                        float lit, float sA, float round, int rt, int rb, int fullWash) {
    if (sA <= 0.004f || x1 - x0 < 0.5f || y1 - y0 < 0.5f) return;
    SheetUD d;
    d.rx0 = x0; d.ry0 = y0; d.rdx = x1 - x0; d.rdy = y1 - y0; d.rlen2 = maxf(1e-3f, d.rdx * d.rdx + d.rdy * d.rdy);
    d.sx0 = sp0; d.sy0 = sp1; d.sdx = sp2 - sp0; d.sdy = sp3 - sp1; d.slen2 = maxf(1e-3f, d.sdx * d.sdx + d.sdy * d.sdy);
    d.edge = clamp01(lit) * 1.30f - 0.15f;
    float clockMs = (float) (NOW % 4000000);
    d.drift = clockMs * 0.00006f;
    d.sheenP = fmodf(clockMs * 0.00010f, 1.f) * 1.4f - 0.2f;
    d.sA = sA; d.fullWash = fullWash;
    d.slowMs = (double) (NOW * 2 / 5); d.span = themedPeriod();
    int step = (int) (px() * 2.f); if (step < 2) step = 2;
    strips(x0, y0, x1, y1, round, rt, rb, step, sheetStrip, &d);
}

static void circle(float cx, float cy, float r, int rgb, float a) {
    uint32_t c = col(rgb, a);
    if ((c >> 24) == 0 || r <= 0) return;
    float s = px();
    float CX = cx * s, CY = cy * s, R = r * s;
    int top = (int) floorf(CY - R), bot = (int) ceilf(CY + R);
    int xl = (int) floorf(CX - R), xr = (int) ceilf(CX + R);
    float sv = g_cov;
    for (int y = top; y < bot; y++) {
        float dy = y + 0.5f - CY;
        int a0 = xr, a1 = xl;   /* solid run [a0, a1) */
        for (int x = xl; x < xr; x++) {
            float dx = x + 0.5f - CX;
            float cv = clamp01(R - sqrtf(dx * dx + dy * dy) + 0.5f);
            if (cv >= (g_noAA ? 0.5f : 0.996f)) { if (a0 == xr) a0 = x; a1 = x + 1; continue; }
            if (g_noAA) continue;
            if (cv <= 0.004f) continue;
            g_cov = sv * cv;
            emitFill(x, y, x + 1, y + 1, c);
            g_cov = sv;
        }
        if (a1 > a0) emitFill(a0, y, a1, y + 1, c);
    }
}
static void circleOutline(float cx, float cy, float r, int rgb, float a) {
    uint32_t c = col(rgb, a);
    if ((c >> 24) == 0 || r <= 0) return;
    float s = px();
    float CX = cx * s, CY = cy * s, R = r * s;
    int top = (int) floorf(CY - R), bot = (int) ceilf(CY + R);
    int xl = (int) floorf(CX - R), xr = (int) ceilf(CX + R);
    float sv = g_cov;
    for (int y = top; y < bot; y++)
        for (int x = xl; x < xr; x++) {
            float dx = x + 0.5f - CX, dy = y + 0.5f - CY;
            float d = sqrtf(dx * dx + dy * dy);
            float cv = clamp01(R - d + 0.5f) - clamp01((R - 1.f) - d + 0.5f);
            if (cv <= 0.004f) continue;
            g_cov = sv * cv;
            emitFill(x, y, x + 1, y + 1, c);
        }
    g_cov = sv;
}
static void glowCircle(float cx, float cy, float r, int rgb, float a) {
    if (a * ga <= 0.004f || r <= 0.5f) return;
    const int n = 8;
    float k = 1.f - powf(1.f - clampf(a, 0.f, 0.999f), 1.f / n);
    g_noAA++;
    for (int i = 0; i < n; i++) circle(cx, cy, r * (1.f - i / (float) n), rgb, k);
    g_noAA--;
}
static void shadowRect(float x0, float y0, float x1, float y1, float round, float thickness, float alpha) {
    if (alpha <= 0.f || thickness <= 0.f) return;
    const int n = 8;
    float k = 1.f - powf(1.f - clampf(alpha, 0.f, 0.999f), 1.f / n);
    g_noAA++;
    for (int i = n; i >= 1; i--) {
        float e = thickness * i / n;
        fill(x0 - e, y0 - e, x1 + e, y1 + e, 0x000000, k, round + e);
    }
    g_noAA--;
}
static void line(float x0, float y0, float x1, float y1, float width, int rgb, float a) {
    uint32_t c = col(rgb, a);
    if ((c >> 24) == 0) return;
    float s = px();
    float X0 = x0 * s, Y0 = y0 * s, X1 = x1 * s, Y1 = y1 * s, W = maxf(1.f, width * s);
    if (Y0 == Y1 || X0 == X1) {
        int hw = iround(W);
        emitFill(iround(minf(X0, X1)), iround(minf(Y0, Y1)),
                 iround(maxf(X0, X1)) + (X0 == X1 ? hw : 0), iround(maxf(Y0, Y1)) + (Y0 == Y1 ? hw : 0), c);
        return;
    }
    /* anti-aliased capsule: coverage from the distance to the segment */
    float half = W * 0.5f;
    int bx0 = (int) floorf(minf(X0, X1) - half - 1), bx1 = (int) ceilf(maxf(X0, X1) + half + 1);
    int by0 = (int) floorf(minf(Y0, Y1) - half - 1), by1 = (int) ceilf(maxf(Y0, Y1) + half + 1);
    float vx = X1 - X0, vy = Y1 - Y0, vl2 = vx * vx + vy * vy;
    float sv = g_cov;
    for (int y = by0; y < by1; y++)
        for (int x = bx0; x < bx1; x++) {
            float px_ = x + 0.5f - X0, py_ = y + 0.5f - Y0;
            float t = clamp01((px_ * vx + py_ * vy) / vl2);
            float ex = px_ - vx * t, ey = py_ - vy * t;
            float cv = clamp01(half - sqrtf(ex * ex + ey * ey) + 0.5f);
            if (cv <= 0.004f) continue;
            g_cov = sv * cv;
            emitFill(x, y, x + 1, y + 1, c);
        }
    g_cov = sv;
}

/* ======================================================================== */
/* Text                                                                     */
/* ======================================================================== */
static int ttfFont(void) { return ST_FONT >= 2; }

static float rawW(int bold, Str s) {
    if (s.n <= 0 || !g_measure) return 0.f;
    int b = bold && ST_BOLD;
    uint64_t k = fnv(s.p, s.n) ^ (b ? 0xA5A5A5A5A5A5A5A5ULL : 0x1234567ULL);
    int fresh; int i = slot(g_wk, g_wu, k, &fresh);
    if (fresh) { g_wv[i] = g_measure(b, s.p, s.n); g_wn++; }
    return g_wv[i];
}
static void clearWidths(void) { memset(g_wu, 0, sizeof g_wu); g_wn = 0; }

static float ts(float fs) {
    float t = fs * S / 7.25f;
    if (ttfFont()) return t;
    float gs = px();
    return maxf(2.f / gs, iround(t * gs) / gs);
}
static float fh(float fs) { return 7.f * ts(fs); }
static float measure(int bold, float fs, Str s) { return rawW(bold, s) * ts(fs); }

static void txtScaled(int bold, float t, float x, float y, Str s, int rgb, float a, int shadow) {
    if (s.n <= 0 || a * ga <= 0.02f) return;
    if (g_nstr + s.n > STR_CAP || g_ncmd + 8 > CMD_CAP) return;
    memcpy(g_str + g_nstr, s.p, (size_t) s.n);
    int32_t* o = g_cmd + g_ncmd; g_ncmd += 8;
    o[0] = OP_TEXT; o[1] = fbits(x); o[2] = fbits(y); o[3] = fbits(t);
    o[4] = (int32_t) col(rgb, a); o[5] = (bold ? 1 : 0) | (shadow ? 2 : 0); o[6] = g_nstr; o[7] = s.n;
    g_nstr += s.n;
}
static void txt(int bold, float fs, float x, float y, Str s, int rgb, float a, int shadow) {
    txtScaled(bold, ts(fs), x, y, s, rgb, a, shadow);
}

static char g_tmp[8][600]; static int g_tmpi;
static Str elide(int bold, float fs, Str s, float maxW) {
    if (measure(bold, fs, s) <= maxW) return s;
    char* b = g_tmp[g_tmpi++ & 7];
    int n = s.n > 560 ? 560 : s.n;
    int first = u8len((unsigned char) s.p[0]);
    if (first > s.n) first = s.n;
    for (;;) {
        n = u8back(s.p, n);
        if (n < first) n = first;
        memcpy(b, s.p, (size_t) n); memcpy(b + n, "...", 3);
        Str r; r.p = b; r.n = n + 3;
        if (n <= first || measure(bold, fs, r) <= maxW) return r;
    }
}
static Str upper(Str s) {
    char* b = g_tmp[g_tmpi++ & 7];
    int n = s.n > 590 ? 590 : s.n;
    for (int i = 0; i < n; i++) { char c = s.p[i]; b[i] = (c >= 'a' && c <= 'z') ? (char) (c - 32) : c; }
    Str r; r.p = b; r.n = n; return r;
}

/* ======================================================================== */
/* Actions                                                                  */
/* ======================================================================== */
static void act(int type, int a, int b, const char* s, int n) {
    if (g_nact + 5 > ACT_CAP) return;
    int off = 0;
    if (s && n > 0 && g_nactstr + n <= ACTSTR_CAP) { off = g_nactstr; memcpy(g_actstr + off, s, (size_t) n); g_nactstr += n; }
    else n = 0;
    int32_t* o = g_act + g_nact; g_nact += 5;
    o[0] = type; o[1] = a; o[2] = b; o[3] = off; o[4] = n;
}

/* ======================================================================== */
/* Animation helpers                                                        */
/* ======================================================================== */
static float hoverOf(uint64_t key, int hovered) {
    int fresh; int i = slot(g_hk, g_hu, key, &fresh);
    if (fresh) g_hv[i] = 0.f;
    float v = g_hv[i];
    float speed = clamp01(DT * (hovered ? 16.f : 9.f));
    v += ((hovered ? 1.f : 0.f) - v) * speed;
    if (v < 0.002f) v = 0.f;
    if (v > 0.998f) v = 1.f;
    g_hv[i] = v;
    return v;
}
static float chase(float v, float target, float rate) {
    if (isnan(v)) return target;
    v += (target - v) * clamp01(DT * rate);
    if (fabsf(v - target) < 0.002f) v = target;
    return v;
}

/* ======================================================================== */
/* Draw context                                                             */
/* ======================================================================== */
typedef struct {
    float a; int live, lmb, rmb;
    int colBody, colSlider, clean;
    int ink, inkMid, inkLo, tshadow;
    float glow;
    int hasSpace; float sp[4];
    float bloomK, bloomMid;
} Ctx;

static float rowH(void) { return ST_ROWH * S; }
static float optionHeight(void) { return rowH() * 0.80f; }
static float rowFs(const Ctx* c) { return c->colBody ? 15.5f : 14.5f; }
static float rowLabelX(const Ctx* c) { return c->colBody ? (c->clean ? 0.f : 8.f) * S : 12.f * S; }

static void drawToggle(const Ctx* c, float x0, float y0, float x1, float y1, float on, float hover) {
    float h = y1 - y0, rad = h * 0.5f;
    fill(x0, y0, x1, y1, 0xFFFFFF, (0.07f + 0.05f * hover) * c->a, rad);
    if (on > 0.004f) gradH(x0, y0, x1, y1, ACCENT, mixc(ACCENT, 0xFFFFFF, 0.28f), on * c->a, rad);
    stroke(x0, y0, x1, y1, 0xFFFFFF, (0.10f + 0.10f * hover) * c->a, rad);
    float knobR = rad - 3.f * S;
    float cx = (x0 + rad) + ((x1 - rad) - (x0 + rad)) * clamp01(on);
    float cy = (y0 + y1) * 0.5f;
    if (on > 0.02f && c->glow > 0.01f) glowCircle(cx, cy, knobR * 3.4f, ACCENT, 0.30f * c->glow * on * c->a);
    circle(cx, cy, maxf(hair(), knobR), 0xFFFFFF, (0.92f + 0.08f * hover) * c->a);
    circleOutline(cx, cy, knobR, 0xFFFFFF, 0.22f * c->a * (1.f - 0.6f * clamp01(on)));
}

static void chevron(float cx, float cy, float t, int rgb, float a) {
    float w = 4.f * S, d = 2.5f * S * (1.f - 2.f * t);
    line(cx - w, cy - d, cx, cy + d, 1.6f * S, rgb, a);
    line(cx, cy + d, cx + w, cy - d, 1.6f * S, rgb, a);
}

/* ---- settings rows ------------------------------------------------------ */
static void tickSet(int si, int bodyOpen) {
    Set* s = &g_sets[si];
    SetState* st = setState(s->h);
    if (s->type == ST_ENUM) {
        int wantOpen = st->enumExtended && bodyOpen;
        st->enumSlide = chase(st->enumSlide, wantOpen ? 1.f : 0.f, wantOpen ? 16.f : 19.f);
        st->enumSelAnim = chase(st->enumSelAnim, (float) s->v, 15.f);
    } else if (s->type == ST_BOOL) {
        st->boolScale = chase(st->boolScale, s->v ? 1.f : 0.f, 16.f);
    }
}
static float settingHeight(int si) {
    Set* s = &g_sets[si];
    if (s->type == ST_HEADER) return 0.f;
    float h = rowH();
    if (s->type == ST_ENUM) h += s->nopts * optionHeight() * easeOutBack(clamp01(setState(s->h)->enumSlide));
    return h;
}

static void drawBoolRow(const Ctx* c, int si, float x0, float y0, float x1, float y1) {
    Set* s = &g_sets[si];
    SetState* st = setState(s->h);
    int hov = c->live && over(x0, y0, x1, y1);
    float h = hoverOf(hk("b", s->h), hov);
    fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c->a, 7.f * S);
    int val = s->v;
    if (hov && c->lmb) { val = !val; act(ACT_BOOL, si, val, 0, 0); }
    float fs = rowFs(c), lx = rowLabelX(c);
    float tw = 36.f * S, th = 19.f * S;
    txt(0, fs, x0 + lx, (y0 + y1 - fh(fs)) * 0.5f, elide(0, fs, s->name, (x1 - x0) - lx - tw - 20.f * S),
        val ? c->ink : c->inkMid, c->a, c->tshadow);
    float sx1 = x1 - 12.f * S, sx0 = sx1 - tw, sy0 = (y0 + y1 - th) * 0.5f;
    drawToggle(c, sx0, sy0, sx1, sy0 + th, easeOutCubic(clamp01(isnan(st->boolScale) ? (float) val : st->boolScale)), h);
}

static Str intStr(int v) {
    char* b = g_tmp[g_tmpi++ & 7];
    char rev[16]; int rn = 0, n = 0, neg = v < 0;
    unsigned int u = neg ? (unsigned int) (-(v + 1)) + 1u : (unsigned int) v;
    do { rev[rn++] = (char) ('0' + u % 10); u /= 10; } while (u && rn < 15);
    if (neg) b[n++] = '-';
    while (rn) b[n++] = rev[--rn];
    Str r; r.p = b; r.n = n; return r;
}

static void drawNumberRow(const Ctx* c, int si, float x0, float y0, float x1, float y1) {
    Set* s = &g_sets[si];
    SetState* st = setState(s->h);
    int hov = c->live && over(x0, y0, x1, y1);
    float h = hoverOf(hk("n", s->h), hov);
    fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c->a, 7.f * S);

    float fs = rowFs(c), padX = 12.f * S, lx = rowLabelX(c);
    float ty = c->colSlider ? (y0 + y1 - fh(fs)) * 0.5f - 2.f * S : y0 + (y1 - y0 - 7.5f * S - fh(fs)) * 0.5f;
    int value = s->v;
    Str val = s->str.n ? s->str : intStr(value);
    float vw = measure(1, fs, val);
    txt(0, fs, x0 + lx, ty, elide(0, fs, s->name, (x1 - x0) - lx - padX - vw - 8.f * S), c->inkMid, c->a, c->tshadow);
    txt(1, fs, x1 - padX - vw, ty, val, c->ink, c->a, c->tshadow);

    float range = (s->max - s->min) > 0 ? (float) (s->max - s->min) : 1.f;
    float trackY = c->colSlider ? y1 - 8.f * S : y1 - 7.5f * S;
    float trackH = c->colSlider ? 6.f * S : 3.5f * S;
    float tx0 = x0 + lx, tx1 = x1 - padX;
    float trackW = maxf(1.f, tx1 - tx0);

    if (hov && c->lmb) gSlider = s->h;
    if (!MOUSEDOWN && gSlider == s->h) gSlider = 0;
    if (gSlider == s->h && MOUSEDOWN && c->live) {
        float v = (MX - tx0) / trackW * range + s->min;
        int iv = iround(clampf(v, (float) s->min, (float) s->max));
        if (iv != value) { act(ACT_INT, si, iv, 0, 0); value = iv; }
    }
    float want = (value - s->min) / range * trackW;
    float speed = gSlider == s->h ? 30.f : 16.f;
    st->sliderEase = isnan(st->sliderEase) ? want : st->sliderEase + (want - st->sliderEase) * clamp01(DT * speed);

    if (c->colSlider) {
        fill(tx0, trackY, tx1, trackY + trackH, 0xFFFFFF, 0.10f * c->a, trackH * 0.5f);
        if (st->sliderEase > 0.5f * S) {
            float fx1 = tx0 + st->sliderEase;
            float rr = minf(trackH * 0.5f, st->sliderEase * 0.5f);
            if (c->hasSpace) themedSheet(tx0, trackY, fx1, trackY + trackH, c->sp[0], c->sp[1], c->sp[2], c->sp[3], 1.f, 0.9f * c->a, rr, 1, 1, 0);
            else themedSheet(tx0, trackY, fx1, trackY + trackH, tx0, trackY, tx1, trackY + trackH, 1.f, 0.9f * c->a, rr, 1, 1, 0);
            int dragging = gSlider == s->h;
            float kr = (3.4f + 1.6f * clamp01(h + (dragging ? 0.6f : 0.f))) * S;
            float ky = trackY + trackH * 0.5f;
            circle(fx1, ky, kr + 1.4f * S, 0x000000, 0.30f * c->a);
            circle(fx1, ky, kr, 0xFFFFFF, c->a);
        }
        return;
    }
    fill(tx0, trackY, tx1, trackY + trackH, 0xFFFFFF, 0.10f * c->a, 2.f * S);
    if (st->sliderEase > 0.5f * S) {
        gradH(tx0, trackY, tx0 + st->sliderEase, trackY + trackH, mixc(ACCENT, 0xFFFFFF, 0.35f), ACCENT, c->a, 2.f * S);
        float kx = tx0 + st->sliderEase, ky = trackY + trackH * 0.5f;
        float kr = (4.f + 1.5f * h) * S;
        if (c->glow > 0.01f) glowCircle(kx, ky, kr * 3.f, ACCENT, 0.35f * c->glow * c->a);
        circle(kx, ky, kr, 0xFFFFFF, c->a);
        circleOutline(kx, ky, kr, 0xFFFFFF, 0.28f * c->a);
    }
}

static void drawEnumRow(const Ctx* c, int si, float x0, float y0, float x1, float y1) {
    (void) y1;
    Set* s = &g_sets[si];
    SetState* st = setState(s->h);
    float base = y0 + rowH();
    uint64_t key = hk("e", s->h);
    int hov = c->live && over(x0, y0, x1, base);
    float h = hoverOf(key, hov);
    fill(x0, y0, x1, base, 0xFFFFFF, 0.035f * h * c->a, 7.f * S);

    float fs = rowFs(c), padX = 12.f * S, lx = rowLabelX(c);
    int cur = s->v < 0 || s->v >= s->nopts ? 0 : s->v;
    Str curS = s->nopts > 0 ? g_opts[s->firstOpt + cur] : L("");
    float cw = measure(1, fs, curS);
    float chevW = 12.f * S;
    float px0 = x1 - padX - cw - chevW - 16.f * S, py0 = y0 + 5.f * S, px1 = x1 - padX, py1 = base - 5.f * S;
    txt(0, fs, x0 + lx, (y0 + base - fh(fs)) * 0.5f, elide(0, fs, s->name, px0 - x0 - lx - 4.f * S), c->inkMid, c->a, c->tshadow);
    fill(px0, py0, px1, py1, 0xFFFFFF, (0.05f + 0.04f * h) * c->a, (py1 - py0) * 0.5f);
    txt(1, fs, px0 + 8.f * S, (py0 + py1 - fh(fs)) * 0.5f, curS, c->ink, c->a, c->tshadow);
    chevron(px1 - 10.f * S, (py0 + py1) * 0.5f, easeOutCubic(st->enumSlide), c->inkMid, c->a);

    if (hov && c->lmb) st->enumExtended = !st->enumExtended;
    if (hov && c->rmb && s->nopts > 0) act(ACT_ENUM, si, (cur + 1) % s->nopts, 0, 0);

    float reveal = easeOutBack(clamp01(st->enumSlide));
    if (reveal <= 0.002f) return;
    float optH = optionHeight();
    int n = s->nopts;
    float visible = n * optH * reveal;
    float listA = clamp01(st->enumSlide * 2.2f);
    float clipPad = 48.f * S;
    pushClip(x0 - clipPad, base, x1 + clipPad, base + visible);
    if (!c->colBody) fillR(x0 + 8.f * S, base, x1 - 8.f * S, base + visible, 0x000000, 0.28f * c->a, 7.f * S, 0, 1);
    float optFs = c->colBody ? 15.5f : 13.5f;
    float optInset = (c->colBody ? 14.f : 10.f) * S;
    float selA = isnan(st->enumSelAnim) ? (float) cur : st->enumSelAnim;
    for (int i = 0; i < n; i++) {
        float ox0 = x0 + optInset, oy0 = base + i * optH, ox1 = x1 - optInset, oy1 = base + (i + 1) * optH;
        if (oy0 >= base + visible) break;
        float sel = 1.f - clamp01(fabsf(i - selA));
        int oHov = c->live && reveal > 0.6f && over(ox0, oy0, ox1, oy1);
        float oh = hoverOf(hki("eo", s->h, i), oHov);
        if (oHov && c->lmb) { act(ACT_ENUM, si, i, 0, 0); st->enumExtended = 0; }
        if (sel > 0.004f || oh > 0.004f)
            fill(ox0, oy0 + hair(), ox1, oy1 - hair(), ACCENT, (0.14f * sel + 0.06f * oh) * c->a * listA, 6.f * S);
        if (sel > 0.004f) fill(ox0, oy0 + 5.f * S, ox0 + 2.5f * S, oy1 - 5.f * S, ACCENT, sel * c->a * listA, 1.5f * S);
        txt(0, optFs, ox0 + (c->colBody ? 6.f : 14.f) * S, (oy0 + oy1 - fh(optFs)) * 0.5f, g_opts[s->firstOpt + i],
            mixc(c->inkLo, c->ink, sel), c->a * listA, c->tshadow);
    }
    popClip();
}

static void commitEdit(void) {
    if (gStrEdit >= 0) {
        act(ACT_TEXT, gStrEdit, 0, gEditBuf, gEditLen);
        gStrEdit = -1;
    }
}

static void drawStringRow(const Ctx* c, int si, float x0, float y0, float x1, float y1) {
    Set* s = &g_sets[si];
    int active = gStrEdit == si;
    int hov = c->live && over(x0, y0, x1, y1);
    float h = hoverOf(hk("s", s->h), hov);
    fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c->a, 7.f * S);
    float fs = rowFs(c), padX = 12.f * S, lx = rowLabelX(c);
    Str value = s->str;
    if (active) { value.p = gEditBuf; value.n = gEditLen; }
    float maxW = (x1 - x0) * 0.40f;
    Str shown = elide(0, 13.f, value.n == 0 ? L("click to edit") : value, maxW);
    float tw = measure(0, 13.f, shown);
    float px0 = x1 - padX - tw - 16.f * S, py0 = y0 + 5.f * S, px1 = x1 - padX, py1 = y1 - 5.f * S;
    txt(0, fs, x0 + lx, (y0 + y1 - fh(fs)) * 0.5f, elide(0, fs, s->name, px0 - x0 - lx - 4.f * S), c->inkMid, c->a, c->tshadow);
    fill(px0, py0, px1, py1, 0xFFFFFF, (active ? 0.12f : 0.05f + 0.04f * h) * c->a, (py1 - py0) * 0.5f);
    txt(0, 13.f, px0 + 8.f * S, (py0 + py1 - fh(13.f)) * 0.5f, shown, value.n == 0 ? c->inkLo : c->ink, c->a, 0);
    if (hov && (c->lmb || c->rmb)) {
        if (active) commitEdit();
        else {
            commitEdit();
            gStrEdit = si;
            gEditLen = s->str.n < (int) sizeof gEditBuf - 8 ? s->str.n : (int) sizeof gEditBuf - 8;
            memcpy(gEditBuf, s->str.p, (size_t) gEditLen);
        }
    }
}

static void drawKeybindRow(const Ctx* c, int mi, float x0, float y0, float x1, float y1) {
    Mod* m = &g_mods[mi];
    int hov = c->live && over(x0, y0, x1, y1);
    float h = hoverOf(hk("k", m->h), hov);
    fill(x0, y0, x1, y1, 0xFFFFFF, 0.035f * h * c->a, 7.f * S);
    if (hov && c->lmb) gBinding = mi;
    float fs = rowFs(c), padX = 12.f * S, lx = rowLabelX(c);
    txt(0, fs, x0 + lx, (y0 + y1 - fh(fs)) * 0.5f, L("Keybind"), c->inkMid, c->a, c->tshadow);
    int waiting = gBinding == mi;
    Str name = waiting ? L("press a key...") : m->keyName;
    float tw = measure(1, fs, name);
    float px0 = x1 - padX - tw - 16.f * S, py0 = y0 + 5.f * S, px1 = x1 - padX, py1 = y1 - 5.f * S;
    if (waiting) fill(px0, py0, px1, py1, ACCENT, 0.22f * c->a, (py1 - py0) * 0.5f);
    else fill(px0, py0, px1, py1, 0xFFFFFF, (0.05f + 0.04f * h) * c->a, (py1 - py0) * 0.5f);
    txt(1, fs, px0 + 8.f * S, (py0 + py1 - fh(fs)) * 0.5f, name, waiting ? ACCENT : c->ink, c->a, c->tshadow);
}

static void drawSetting(const Ctx* c, int si, float x0, float y0, float x1, float y1) {
    switch (g_sets[si].type) {
    case ST_BOOL: drawBoolRow(c, si, x0, y0, x1, y1); break;
    case ST_INT:  drawNumberRow(c, si, x0, y0, x1, y1); break;
    case ST_ENUM: drawEnumRow(c, si, x0, y0, x1, y1); break;
    case ST_TEXT: drawStringRow(c, si, x0, y0, x1, y1); break;
    default: break;
    }
}

/* reset pill (drawResetPill) */
static void drawResetPill(const Ctx* c, float bx, float y, float pw, float ph) {
    int hov = c->live && over(bx, y, bx + pw, y + ph);
    float h = hoverOf(hk("stylereset", 0), hov);
    fill(bx, y, bx + pw, y + ph, 0x1E212A, 0.85f * c->a, 4.f * S);
    if (h > 0.004f) fill(bx, y, bx + pw, y + ph, 0xFFFFFF, 0.05f * h * c->a, 4.f * S);
    stroke(bx, y, bx + pw, y + ph, 0xFFFFFF, (0.08f + 0.14f * h) * c->a, 4.f * S);
    Str label = L("Reset to defaults");
    txt(0, 12.f, bx + (pw - measure(0, 12.f, label)) * 0.5f, y + (ph - fh(12.f)) * 0.5f, label, hov ? c->ink : c->inkLo, c->a, 0);
    if (hov && c->lmb) { act(ACT_STYLE_RESET, 0, 0, 0, 0); clearWidths(); }
}

/* ======================================================================== */
/* Search                                                                   */
/* ======================================================================== */
static int wantsSearchKeys(void) { return gBinding < 0 && gStrEdit < 0; }

static void feedSearchChar(int cp) {
    if (!wantsSearchKeys()) return;
    if (cp == 0x08) {
        if (gSearchLen == 0) return;
        gSearchLen = u8back(gSearch, gSearchLen);
        if (gRevealN > 0) gRevealN--;
    } else if (cp >= 0x20 && cp != 0x7F) {
        if (u8count(gSearch, gSearchLen) >= 48 || gSearchLen + 4 >= (int) sizeof gSearch) return;
        gSearchLen += u8put(gSearch + gSearchLen, cp);
        if (gRevealN < 64) gReveal[gRevealN++] = 0.f;
    }
}

static void drawSearchText(const Ctx* c, float cx0, float cy0, float cx1, float mul) {
    Str q; q.p = gSearch; q.n = gSearchLen;
    float fs = 18.f * mul;
    int len = u8count(q.p, q.n);
    if (len == 0) {
        Str hint = L("Type anything to search...");
        float hw = measure(0, fs, hint);
        txt(0, fs, (cx0 + cx1) * 0.5f - hw * 0.5f, cy0 + 2.f * S, hint, K_TEXT_LO, 0.85f * c->a, 0);
        return;
    }
    while (gRevealN < len && gRevealN < 64) gReveal[gRevealN++] = 1.f;
    if (gRevealN > len) gRevealN = len;
    float totalW = measure(0, fs, q);
    float targetX = (cx0 + cx1) * 0.5f - totalW * 0.5f;
    if (gAnchorX < 0.f) gAnchorX = targetX;
    gAnchorX += (targetX - gAnchorX) * clamp01(DT * 12.f);
    if (fabsf(targetX - gAnchorX) < 0.25f * S) gAnchorX = targetX;
    float textY = cy0 + 2.f * S;
    float revealSpeed = clamp01(DT * 9.f);
    float x = gAnchorX;
    pushClip(cx0, cy0 - 4.f * S, cx1, cy0 + fh(fs) + 8.f * S);
    int gi = 0;
    for (int off = 0; off < q.n;) {
        int l = u8len((unsigned char) q.p[off]);
        if (off + l > q.n) l = q.n - off;
        Str glyph; glyph.p = q.p + off; glyph.n = l;
        off += l;
        float r = gi < 64 ? gReveal[gi] : 1.f;
        r += (1.f - r) * revealSpeed;
        if (r > 0.996f) r = 1.f;
        if (gi < 64) gReveal[gi] = r;
        gi++;
        float e = easeOutBack(r);
        float w = measure(0, fs, glyph);
        txt(0, fs, x, textY + (1.f - e) * 4.f * S, glyph, 0xFFFFFF, clamp01(e) * c->a, c->tshadow);
        x += w;
    }
    popClip();
    float caretA = (float) ((sin(NOW / 150.0) + 1.0) * 0.5);
    fill(x + 3.f * S, textY - hair(), x + 4.5f * S, textY + fh(fs) + hair(), 0xFFFFFF, (0.25f + 0.75f * caretA) * c->a, hair());
}

/* ======================================================================== */
/* Panel layout                                                             */
/* ======================================================================== */
#define K_PANEL_W 960.f
#define K_PANEL_H 690.f
#define K_RAIL_W  164.f
#define K_HEAD_H  52.f
#define K_PAD     14.f

static Str modeOf(int mi) {
    Mod* m = &g_mods[mi];
    for (int k = 0; k < m->setCount; k++) {
        Set* s = &g_sets[m->firstSet + k];
        if (s->type == ST_ENUM && s->nopts > 0) {
            int v = s->v < 0 || s->v >= s->nopts ? 0 : s->v;
            if (g_opts[s->firstOpt + v].n > 0) return g_opts[s->firstOpt + v];
        }
    }
    return L("");
}

static void tickMod(int mi, int bodyOpen) {
    Mod* m = &g_mods[mi];
    ModState* ms = modState(m->h);
    ms->cAnim = chase(ms->cAnim, ms->expanded ? 1.f : 0.f, ms->expanded ? 12.f : 15.f);
    ms->enableAnim = chase(ms->enableAnim, m->enabled ? 1.f : 0.f, m->enabled ? 15.f : 18.f);
    for (int k = 0; k < m->setCount; k++) tickSet(m->firstSet + k, bodyOpen);
}

static float cardHeaderHeight(void) { return 40.f * S; }
static float cardBodyHeight(int mi) {
    Mod* m = &g_mods[mi];
    float h = 0.f;
    for (int k = 0; k < m->setCount; k++) h += settingHeight(m->firstSet + k);
    h += rowH();
    if (h > 0.f) h += 8.f * S;
    return h;
}
static float cardHeight(int mi) { return cardHeaderHeight() + cardBodyHeight(mi) * easeOutBack(clamp01(modState(g_mods[mi].h)->cAnim)); }

static void drawPinGlyph(float x, float y, float sz, int rgb, float a) {
    float cx = x + sz * 0.5f;
    fill(cx - sz * 0.26f, y + sz * 0.08f, cx + sz * 0.26f, y + sz * 0.42f, rgb, a, sz * 0.10f);
    fill(cx - sz * 0.40f, y + sz * 0.42f, cx + sz * 0.40f, y + sz * 0.54f, rgb, a, sz * 0.06f);
    line(cx, y + sz * 0.54f, cx, y + sz * 0.95f, maxf(hair(), sz * 0.09f), rgb, a);
}

static void drawCard(const Ctx* c, int mi, float bx0, float by0, float bx1, float by1) {
    Mod* m = &g_mods[mi];
    ModState* ms = modState(m->h);
    float opacity = ST_OPACITY / 100.f;
    float headH = cardHeaderHeight();
    float hy1 = by0 + headH;
    float en = easeOutCubic(clamp01(isnan(ms->enableAnim) ? 0.f : ms->enableAnim));
    int hovHead = c->live && over(bx0, by0, bx1, hy1);
    float h = hoverOf(hk("card", m->h), hovHead);
    float cardRound = 6.f * S;
    fill(bx0, by0, bx1, by1, 0x000000, 0.16f * opacity * c->a, cardRound);
    if (h > 0.004f) fill(bx0, by0, bx1, by1, 0x000000, 0.10f * h * c->a, cardRound);

    int pinned = ms->pinned;
    int hovCard = c->live && over(bx0, by0, bx1, by1);
    float pinShowTarget = (pinned || hovCard) ? 1.f : 0.f;
    ms->pinShow = chase(ms->pinShow, pinShowTarget, pinShowTarget > 0.5f ? 15.f : 10.f);
    ms->pinAnim = chase(ms->pinAnim, pinned ? 1.f : 0.f, pinned ? 17.f : 13.f);
    float pinS = 14.f * S;
    float pinHome = bx1 - 12.f * S - pinS;
    float pinShow = easeOutCubic(ms->pinShow);
    float pinX = pinHome + (1.f - pinShow) * 10.f * S;
    float prx0 = pinHome - 4.f * S, prx1 = pinHome + pinS + 4.f * S;
    int pinClicked = hovHead && c->lmb && over(prx0, by0, prx1, hy1);
    if (hovHead) {
        if (pinClicked) ms->pinned = !ms->pinned;
        else if (c->lmb) act(ACT_TOGGLE, mi, 0, 0, 0);
        if (c->rmb) ms->expanded = !ms->expanded;
    }

    float nameSize = 15.f;
    float nameX = bx0 + 12.f * S;
    Str mode = modeOf(mi);
    int hasDesc = mode.n > 0;
    float nameY = hasDesc ? by0 + 6.f * S : by0 + (headH - fh(nameSize)) * 0.5f;
    int nameCol = en > 0.5f ? ACCENT : 0xFFFFFF;
    float nameMax = (pinHome - 18.f * S - 8.f * S) - nameX;
    txt(1, nameSize, nameX, nameY, elide(1, nameSize, m->name, nameMax), nameCol, c->a, c->tshadow);
    if (hasDesc) {
        float ds = 11.5f;
        float descMaxW = (bx1 - 12.f * S - pinS - 16.f * S - 18.f * S) - nameX;
        txt(0, ds, nameX, nameY + fh(nameSize) + 2.5f * S, elide(0, ds, mode, descMaxW), K_TEXT_LO, 0.9f * c->a, 0);
    }
    int hasBody = cardBodyHeight(mi) > 0.5f;
    if (hasBody) chevron(pinHome - 18.f * S, by0 + headH * 0.5f, easeOutCubic(ms->cAnim), K_TEXT_LO, (0.6f + 0.4f * h) * c->a);
    if (ms->pinShow > 0.004f) {
        float pinHover = hoverOf(hk("pin", m->h), c->live && over(prx0, by0, prx1, hy1));
        float pa = easeOutCubic(ms->pinAnim);
        float pinA = pinShow * (0.42f + 0.30f * pinHover + 0.28f * pa) * c->a;
        if (pinA > 0.01f) drawPinGlyph(pinX, by0 + (headH - pinS) * 0.5f - pa * 1.5f * S, pinS, mixc(K_TEXT_LO, ACCENT, pa), pinA);
    }
    if (ms->cAnim <= 0.002f || !hasBody) return;

    float openT = clamp01(ms->cAnim);
    float bodyH = cardBodyHeight(mi) * easeOutBack(openT);
    float contentA = clamp01(openT * 2.2f);
    float drop = (1.f - easeOutCubic(clamp01(openT * 1.5f))) * 7.f * S;
    float bdy0 = hy1, bdy1 = hy1 + bodyH;
    fillR(bx0, bdy0, bx1, bdy1, 0x000000, 0.22f * opacity * c->a * contentA, cardRound, 0, 1);
    line(bx0 + 10.f * S, bdy0, bx1 - 10.f * S, bdy0, hair(), 0xFFFFFF, 0.05f * c->a * contentA);
    Ctx bc = *c;
    bc.a = c->a * contentA;
    if (openT < 0.85f) { bc.live = 0; bc.lmb = 0; bc.rmb = 0; }
    pushClip(bx0, bdy0, bx1, bdy1);
    float y = bdy0 + 4.f * S + drop;
    float inset = 8.f * S;
    for (int k = 0; k < m->setCount; k++) {
        int si = m->firstSet + k;
        float sh = settingHeight(si);
        if (y < bdy1 && y + sh > bdy0) drawSetting(&bc, si, bx0 + inset, y, bx1 - inset, y + sh);
        y += sh;
    }
    if (y < bdy1) drawKeybindRow(&bc, mi, bx0 + inset, y, bx1 - inset, y + rowH());
    popClip();
}

static void drawPanelShell(const Ctx* c, float px0, float py0, float px1, float py1, float railX1) {
    if (c->a <= 0.004f) return;
    float r = ST_ROUND * S;
    float opacity = ST_OPACITY / 100.f, shK = ST_SHADOWK / 100.f;
    if (ST_SHADOW && shK > 0.001f) shadowRect(px0, py0, px1, py1, r, 20.f * S, 0.55f * shK * c->a * 0.85f);
    fill(px0, py0, px1, py1, K_PANEL, 0.985f * opacity * c->a, r);
    stroke(px0, py0, px1, py1, 0xFFFFFF, 0.055f * c->a, r);
    line(railX1, py0 + r * 0.5f, railX1, py1 - r * 0.5f, hair(), 0xFFFFFF, 0.05f * c->a);
}

static void drawRailItem(const Ctx* c, float x0, float y0, float x1, float y1, Str label, int active, uint64_t key, float labelScale) {
    int hov = c->live && over(x0, y0, x1, y1);
    float h = hoverOf(key, hov);
    if (h > 0.004f && !active) fill(x0, y0, x1, y1, 0xFFFFFF, 0.04f * h * c->a, 7.f * S);
    if (active) fill(x0, y0, x1, y1, 0xFFFFFF, 0.055f * c->a, 7.f * S);
    float tx = x0 + 14.f * S + 2.f * h * S;
    int tc = active ? ACCENT : K_TEXT_MID;
    float ta = active ? 1.f : 0.72f + 0.28f * h;
    txtScaled(active, labelScale, tx, (y0 + y1 - 7.f * labelScale) * 0.5f, label, tc, c->a * ta, c->tshadow);
}

static void startClose(void);

static void drawPanelStyleBody(const Ctx* c, const Ctx* cc, float cx0, float cy0, float cx1, float cy1, float contentSlide) {
    for (int k = 0; k < g_styleCount; k++) tickSet(g_styleFirst + k, 1);
    float viewH = cy1 - cy0;
    float maxScroll = maxf(0.f, gStyleBodyH - viewH);
    if (c->live && over(cx0, cy0, cx1, cy1) && WHEEL != 0.f) gScrollT -= WHEEL * 60.f * S;
    gScrollT = clampf(gScrollT, 0.f, maxScroll);
    gScroll += (gScrollT - gScroll) * clamp01(DT * 14.f);
    float y = cy0 - gScroll + contentSlide;
    float top = y;
    for (int k = 0; k < g_styleCount; k++) {
        int si = g_styleFirst + k;
        Set* s = &g_sets[si];
        if (s->type == ST_HEADER) {
            y += (y == top ? 2.f : 12.f) * S;
            txt(1, 12.5f, cx0 + 12.f * S, y, upper(s->name), K_TEXT_LO, cc->a, 0);
            y += fh(12.5f) + 8.f * S;
            continue;
        }
        float sh = settingHeight(si);
        if (y + sh > cy0 && y < cy1) drawSetting(cc, si, cx0, y, cx1, y + sh);
        y += sh;
    }
    y += 12.f * S;
    drawResetPill(cc, cx0 + 12.f * S, y, 140.f * S, 24.f * S);
    y += 24.f * S + 8.f * S;
    gStyleBodyH = y - top;
    if (maxScroll > 1.f) {
        float trackX = cx1 + 3.f * S;
        float thumbH = maxf(28.f * S, viewH * viewH / maxf(viewH, gStyleBodyH));
        float thumbY = cy0 + (viewH - thumbH) * (gScroll / maxScroll);
        fill(trackX, cy0, trackX + 3.f * S, cy1, 0xFFFFFF, 0.04f * c->a, 1.5f * S);
        fill(trackX, thumbY, trackX + 3.f * S, thumbY + thumbH, ACCENT, 0.55f * c->a, 1.5f * S);
    }
}

static void panelDraw(Ctx c, float restW, float restH) {
    float px0 = gPanelX, py0 = gPanelY, px1 = gPanelX + restW, py1 = gPanelY + restH;
    float railW = K_RAIL_W * S;
    float rx0 = px0, ry0 = py0, rx1 = px0 + railW, ry1 = py1;
    drawPanelShell(&c, px0, py0, px1, py1, rx1);

    float headH = K_HEAD_H * S;
    float hx0 = rx1, hy0 = py0, hx1 = px1, hy1 = py0 + headH;
    if (c.live && !gDragging && CLICKL && over(hx0, hy0, hx1, hy1)) {
        gDragging = 1; gDragDX = MX - gPanelX; gDragDY = MY - gPanelY;
    }
    if (gDragging) {
        if (MOUSEDOWN) { gPanelX = MX - gDragDX; gPanelY = MY - gDragDY; }
        else gDragging = 0;
    }
    {
        Str title = gTab == 1 ? L("Settings") : (gCategory < 0 || gCategory >= g_ncats ? L("All") : g_cats[gCategory].name);
        float tsz = 21.f;
        txt(1, tsz, hx0 + K_PAD * S, hy0 + (headH - fh(tsz)) * 0.5f - hair(), title, K_TEXT_HI, c.a, c.tshadow);
        line(hx0 + K_PAD * S, hy1, hx1 - K_PAD * S, hy1, hair(), 0xFFFFFF, 0.055f * c.a);
    }

    /* rail */
    {
        float bs = 17.f;
        txt(1, bs, rx0 + 14.f * S, ry0 + 18.f * S, L("haruaddon"), K_TEXT_HI, c.a, c.tshadow);
        float bw = measure(1, bs, L("haruaddon"));
        if (g_version.n > 0) {
            char* vb = g_tmp[g_tmpi++ & 7]; int vn = g_version.n < 60 ? g_version.n : 60;
            vb[0] = 'v'; memcpy(vb + 1, g_version.p, (size_t) vn);
            Str ver; ver.p = vb; ver.n = vn + 1;
            float vx = rx0 + 14.f * S + bw + 6.f * S;
            if (vx + measure(0, 11.f, ver) <= rx1 - 6.f * S) txt(0, 11.f, vx, ry0 + 18.f * S + (fh(bs) - fh(11.f)), ver, ACCENT, c.a, 0);
            else txt(0, 11.f, rx0 + 14.f * S, ry0 + 18.f * S + fh(bs) + 3.f * S, ver, ACCENT, c.a, 0);
        }
        float itemH = 34.f * S;
        float top = ry0 + headH + 6.f * S;
        float ix = rx0 + 8.f * S, iw = rx1 - 8.f * S;
        float gs = px();
        float railTs = ts(19.f);
        float avail = (iw - ix) - 14.f * S;
        float widest = rawW(0, L("Close"));
        for (int i = 0; i < g_ncats; i++) widest = maxf(widest, rawW(0, g_cats[i].name));
        widest = maxf(widest, rawW(0, L("Settings")));
        if (ttfFont()) railTs = minf(railTs, avail / maxf(1.f, widest));
        else while (railTs > 1.f / gs && widest * railTs > avail) railTs -= 1.f / gs;
        int n = g_ncats + 1;
        for (int e = 0; e < n; e++) {
            int isAll = e == 0;
            float r0 = top + e * itemH, r1 = top + (e + 1) * itemH;
            int active = gTab == 0 && (isAll ? gCategory < 0 : gCategory == e - 1);
            drawRailItem(&c, ix, r0, iw, r1, isAll ? L("All") : g_cats[e - 1].name, active, hki("rail", 0, e), railTs);
            if (c.live && c.lmb && over(ix, r0, iw, r1)) {
                int newCat = isAll ? -1 : e - 1;
                if (gTab != 0 || gCategory != newCat) { gTabFade = 0.f; gScrollT = gScroll = 0.f; }
                gTab = 0; gCategory = newCat;
            }
        }
        float extraTop = top + n * itemH + 20.f * S;
        line(ix + 6.f * S, extraTop - 11.f * S, iw - 6.f * S, extraTop - 11.f * S, hair(), 0xFFFFFF, 0.045f * c.a);
        drawRailItem(&c, ix, extraTop, iw, extraTop + itemH, L("Settings"), gTab == 1, hk("railx0", 0), railTs);
        if (c.live && c.lmb && over(ix, extraTop, iw, extraTop + itemH)) {
            if (gTab != 1) { gTabFade = 0.f; gScrollT = gScroll = 0.f; }
            gTab = 1;
        }
        float cl0 = ry1 - 42.f * S, cl1 = ry1 - 12.f * S;
        drawRailItem(&c, ix, cl0, iw, cl1, L("Close"), 0, hk("railclose", 0), railTs);
        if (c.live && c.lmb && over(ix, cl0, iw, cl1)) startClose();
    }

    /* content */
    gTabFade += (1.f - gTabFade) * clamp01(DT * 11.f);
    if (gTabFade > 0.996f) gTabFade = 1.f;
    Ctx cc = c;
    cc.a = c.a * gTabFade;
    float contentSlide = (1.f - easeOutCubic(gTabFade)) * 16.f * S;
    float cx0 = rx1 + K_PAD * S, cy0 = hy1 + K_PAD * S - 4.f * S, cx1 = px1 - K_PAD * S, cy1 = py1 - K_PAD * S;

    pushClip(cx0 - 6.f * S, cy0, cx1 + 6.f * S, cy1);
    if (gTab == 1) {
        drawPanelStyleBody(&c, &cc, cx0, cy0, cx1, cy1, contentSlide);
    } else {
        float searchLineH = 18.f * S + 14.f * S;
        drawSearchText(&c, cx0, cy0, cx1, 1.f);

        static int mods[MAX_MODS]; int modCount = 0;
        Str q; q.p = gSearch; q.n = gSearchLen;
        int c0 = gCategory < 0 ? 0 : (gCategory < g_ncats ? gCategory : g_ncats - 1);
        int c1 = gCategory < 0 ? g_ncats : c0 + 1;
        for (int ci = c0; ci < c1 && ci >= 0; ci++) {
            for (int k = 0; k < g_cats[ci].modCount; k++) {
                int mi = g_cats[ci].firstMod + k;
                ModState* ms = modState(g_mods[mi].h);
                int match = q.n == 0 || icontains(g_mods[mi].name, q);
                ms->searchAnim += ((match ? 1.f : 0.f) - ms->searchAnim) * clamp01(DT * (match ? 14.f : 17.f));
                if (ms->searchAnim < 0.002f) ms->searchAnim = 0.f;
                if (ms->searchAnim > 0.998f) ms->searchAnim = 1.f;
                if (ms->searchAnim > 0.004f && modCount < MAX_MODS) mods[modCount++] = mi;
            }
        }
        int matchCount = 0;
        for (int i = 0; i < modCount; i++) if (modState(g_mods[mods[i]].h)->searchAnim > 0.5f) matchCount++;
        for (int i = 1; i < modCount; i++) {   /* stable: by name */
            int v = mods[i], j = i - 1;
            while (j >= 0 && icmp(g_mods[mods[j]].name, g_mods[v].name) > 0) { mods[j + 1] = mods[j]; j--; }
            mods[j + 1] = v;
        }
        for (int i = 1; i < modCount; i++) {   /* stable: pinned first */
            int v = mods[i], j = i - 1;
            int pv = modState(g_mods[v].h)->pinned;
            while (j >= 0 && pv && !modState(g_mods[mods[j]].h)->pinned) { mods[j + 1] = mods[j]; j--; }
            mods[j + 1] = v;
        }
        for (int i = 0; i < modCount; i++) tickMod(mods[i], modState(g_mods[mods[i]].h)->expanded);

        float cardGap = 9.f * S;
        const int kCols = 2;
        float cardW = (cx1 - cx0 - cardGap * (kCols - 1)) / kCols;
        int rowCount = (modCount + kCols - 1) / kCols;
        static float slotH[MAX_MODS];
        for (int i = 0; i < modCount; i++) slotH[i] = cardHeight(mods[i]) * easeOutCubic(modState(g_mods[mods[i]].h)->searchAnim);
        float total = 0.f;
        for (int r = 0; r < rowCount; r++) {
            float rh = 0.f;
            for (int k = 0; k < kCols && r * kCols + k < modCount; k++) rh = maxf(rh, slotH[r * kCols + k]);
            total += rh + cardGap;
        }
        total = maxf(0.f, total - cardGap);
        float viewH = cy1 - cy0 - searchLineH;
        float maxScroll = maxf(0.f, total - viewH);
        if (c.live && over(cx0, cy0, cx1, cy1) && WHEEL != 0.f) gScrollT -= WHEEL * 60.f * S;
        gScrollT = clampf(gScrollT, 0.f, maxScroll);
        gScroll += (gScrollT - gScroll) * clamp01(DT * 14.f);

        float y = cy0 - gScroll + contentSlide + searchLineH;
        for (int r = 0; r < rowCount; r++) {
            float rh = 0.f;
            for (int k = 0; k < kCols; k++) {
                int idx = r * kCols + k;
                if (idx >= modCount) break;
                rh = maxf(rh, slotH[idx] + cardGap * easeOutCubic(modState(g_mods[mods[idx]].h)->searchAnim));
            }
            for (int k = 0; k < kCols; k++) {
                int idx = r * kCols + k;
                if (idx >= modCount) break;
                float sa = easeOutCubic(modState(g_mods[mods[idx]].h)->searchAnim);
                float ch = slotH[idx];
                float x = cx0 + k * (cardW + cardGap);
                if (y + ch > cy0 - 4.f && y < cy1 + 4.f && ch > 1.f) {
                    Ctx sc = cc;
                    sc.a = cc.a * sa;
                    sc.live = cc.live && sa > 0.85f;
                    sc.lmb = sc.live && cc.lmb;
                    sc.rmb = sc.live && cc.rmb;
                    float sl = (1.f - sa) * 26.f * S;
                    pushClip(x - 6.f * S, y, x + cardW + 6.f * S, y + ch);
                    drawCard(&sc, mods[idx], x + sl, y, x + cardW + sl, y + ch);
                    popClip();
                }
            }
            y += rh;
        }
        if (matchCount == 0) {
            Str msg = gSearchLen ? L("No modules match that search.") : L("This category is empty.");
            txt(0, 14.5f, cx0 + hair() * 2, cy0 + 10.f * S + searchLineH, msg, K_TEXT_LO, cc.a, 0);
        }
        if (maxScroll > 1.f) {
            float trackX = cx1 + 3.f * S;
            float frac = viewH / maxf(viewH, total);
            float thumbH = maxf(28.f * S, viewH * frac);
            float thumbY = cy0 + (viewH - thumbH) * (gScroll / maxScroll);
            fill(trackX, cy0, trackX + 3.f * S, cy1, 0xFFFFFF, 0.04f * c.a, 1.5f * S);
            fill(trackX, thumbY, trackX + 3.f * S, thumbY + thumbH, ACCENT, 0.55f * c.a, 1.5f * S);
        }
    }
    popClip();
}

/* ======================================================================== */
/* Columns layout                                                           */
/* ======================================================================== */
#define K_COL_W 272.f

static void drawGlassCard(float x0, float y0, float x1, float y1, float a, float round) {
    float surface = clamp01(ST_OPACITY / 100.f), shK = ST_SHADOWK / 100.f;
    if (a <= 0.004f || x1 - x0 < 0.5f || y1 - y0 < 0.5f) return;
    if (ST_SHADOW && shK > 0.001f) shadowRect(x0, y0, x1, y1, round, 26.f * S, 0.58f * shK * a * surface * 0.85f);
    fill(x0, y0, x1, y1, kSlab, 0.96f * a * surface, round);
}

static void drawRowMinimal(float x0, float y0, float x1, float y1, float lit, float hov, int dent,
                           float sA, float round, int isOpen, int clean, const float* full,
                           const float* space, float sheetRound, int fullWash, float joinExt, int joinUp) {
    if (sA <= 0.004f || x1 - x0 < 0.5f || y1 - y0 < 0.5f) return;
    if (clean) {
        float ax0 = full ? full[0] : x0, ay0 = full ? full[1] : y0, ax1 = full ? full[2] : x1, ay1 = full ? full[3] : y1;
        if (ax1 - ax0 < 0.5f) return;
        int rb = sheetRound > 0.f;
        if (lit > 0.004f) {
            float wipe = easeOutCubic(clamp01(lit));
            themedSheet(ax0, ay0, ax1, ay1, space[0], space[1], space[2], space[3], wipe, sA, sheetRound, 0, rb, fullWash);
        }
        if (dent) fillR(ax0, ay0, ax1, ay1, 0xFFFFFF, 0.07f * sA, sheetRound, 0, rb);
        else if (hov > 0.004f) fillR(ax0, ay0, ax1, ay1, 0xFFFFFF, 0.05f * hov * sA, sheetRound, 0, rb);
        else if (isOpen) fillR(ax0, ay0, ax1, ay1, 0xFFFFFF, 0.035f * sA, sheetRound, 0, rb);
        return;
    }
    float fy1 = y1 + joinExt;
    int rt = !joinUp, rb = !(joinExt > 0.f);
    int top = mixc(kRow, kRowHi, 0.20f + 0.60f * hov);
    int bot = mixc(kRowLo, kRow, 0.20f + 0.45f * hov);
    if (dent) { top = kRowLo; bot = mixc(kRowLo, kSlab, 0.45f); }
    float faceA = 0.94f * sA * clamp01(ST_OPACITY / 100.f);
    gradV(x0, y0, x1, fy1, top, faceA, bot, faceA, round, rt, rb);
    if (lit > 0.004f || isOpen) {
        float k = maxf(lit, isOpen ? 0.55f : 0.f);
        themedSheet(x0, y0, x1, fy1, space[0], space[1], space[2], space[3], 1.f, k * sA, round, rt, rb, fullWash);
        shadeDiag(x0, y0, x1, fy1, 0xFFFFFF, 0.16f * k * sA, 0xFFFFFF, 0.f, round, rt, rb);
    }
}

static void drawWell(float x0, float y0, float x1, float y1, float a, float round) {
    a *= clamp01(ST_OPACITY / 100.f);
    if (a <= 0.004f || x1 - x0 < 0.5f || y1 - y0 < 0.5f) return;
    fill(x0, y0, x1, y1, kWell, 0.85f * a, round);
}

static Ctx rowCtx(const Ctx* c, float appear, int* rowIdx, float* slideX, float* slideY) {
    float rk = c->colBody ? clamp01(appear) : clamp01(appear * 3.f - (*rowIdx) * 0.14f);
    float e = 1.f - easeOutCubic(rk);
    *slideX = e * (((*rowIdx) & 1) ? 16.f : -16.f) * S;
    *slideY = 0.f;
    Ctx rc = *c;
    rc.a = c->a * rk;
    if (rk < 0.995f) { rc.live = 0; rc.lmb = 0; rc.rmb = 0; }
    (*rowIdx)++;
    return rc;
}

/* A module's flyout: all its settings plus the keybind (layoutSettingList + kFlyGroup). */
static float flyList(const Ctx* c, int mi, float ax0, float ay0, float ax1, int draw) {
    Mod* m = &g_mods[mi];
    const float inset = 7.f * S, rowInset = 2.f * S, rowGap = 2.f * S;
    float need = m->setCount > 0 ? rowGap : 0.f;
    for (int k = 0; k < m->setCount; k++) need += settingHeight(m->firstSet + k);
    need += rowH();
    float wy1 = ay0 + need + 2.f * inset;
    if (draw) {
        float ry = ay0 + inset;
        float lx = ax0 + rowInset, rx = ax1 - rowInset;
        int rowIdx = 0;
        for (int k = 0; k <= m->setCount; k++) {
            int isBind = k == m->setCount;
            int si = isBind ? -1 : m->firstSet + k;
            float sh = isBind ? rowH() : settingHeight(si);
            float slideX, slideY;
            Ctx rc = rowCtx(c, 1.f, &rowIdx, &slideX, &slideY);
            if (c->bloomK < 0.999f) slideY += (c->bloomMid - (ry + sh * 0.5f)) * (1.f - c->bloomK);
            float r0 = ry + slideY;
            if (isBind) drawKeybindRow(&rc, mi, lx + slideX, r0, rx + slideX, r0 + sh);
            else drawSetting(&rc, si, lx + slideX, r0, rx + slideX, r0 + sh);
            ry += sh;
        }
    }
    return maxf(0.f, wy1 - ay0);
}

/* The Settings card: the style rows in titled groups (layoutSettingList + kColGroups). */
static float styleList(const Ctx* c, float ax0, float ay0, float ax1, float clipY0, float clipY1, int draw, float appear) {
    const float inset = 7.f * S, rowInset = inset, rowGap = 2.f * S;
    const float headGap = 22.f * S, grpGap = 15.f * S;
    float y = ay0;
    int k = 0;
    while (k < g_styleCount) {
        Str title = L("");
        if (g_sets[g_styleFirst + k].type == ST_HEADER) { title = g_sets[g_styleFirst + k].name; k++; }
        int g0 = k;
        while (k < g_styleCount && g_sets[g_styleFirst + k].type != ST_HEADER) k++;
        int g1 = k;
        if (g1 == g0) continue;
        float need = rowGap;
        for (int j = g0; j < g1; j++) need += settingHeight(g_styleFirst + j);
        float top = y + (title.n ? headGap : 0.f);
        float wy0 = top, wy1 = top + need + 2.f * inset;
        float wr = minf((ST_ROUND * 0.5f + 12.f) * S * 0.7f, 11.f * S);
        if (draw) {
            Ctx hc = *c;
            hc.a = c->a * clamp01(appear * 1.6f);
            if (title.n) {
                float tfs = 11.f;
                float tx = ax0 + inset;
                Str up = upper(title);
                txt(1, tfs, tx, y + 5.f * S, up, c->inkMid, hc.a, 0);
                float ruleY = y + 5.f * S + fh(tfs) * 0.5f;
                float lx = tx + measure(1, tfs, up) + 8.f * S;
                line(lx, ruleY, ax1 - inset, ruleY, hair(), 0xFFFFFF, 0.10f * hc.a);
            }
            drawWell(ax0, wy0, ax1, wy1, hc.a, wr);
            float ry = wy0 + inset;
            float lx = ax0 + rowInset, rx = ax1 - rowInset;
            int rowIdx = 0;
            for (int j = g0; j < g1; j++) {
                int si = g_styleFirst + j;
                float sh = settingHeight(si);
                float slideX, slideY;
                Ctx rc = rowCtx(c, appear, &rowIdx, &slideX, &slideY);
                float r0 = ry + slideY;
                if (r0 + sh > clipY0 - 64.f && r0 < clipY1 + 64.f) drawSetting(&rc, si, lx + slideX, r0, rx + slideX, r0 + sh);
                ry += sh;
            }
        }
        y = wy1 + grpGap;
    }
    float rh = 22.f * S;
    y -= grpGap;
    y += 4.f * S;
    if (draw) drawResetPill(c, ax0 + 2.f * S, y, 124.f * S, rh);
    y += rh;
    return maxf(0.f, y - ay0);
}

/* Simple vector category glyphs (stand-ins for the icon font). */
static void drawCatIcon(int idx, Str name, float x, float y, float sz, int rgb, float a) {
    float cx = x + sz * 0.5f, cy = y + sz * 0.5f, lw = maxf(hair(), sz * 0.11f);
    int kind = idx % 5;
    if (icontains(name, L("dungeon"))) kind = 0;
    else if (icontains(name, L("fish"))) kind = 1;
    else if (icontains(name, L("misc"))) kind = 2;
    else if (icontains(name, L("overlay"))) kind = 3;
    else if (icontains(name, L("render")) || icontains(name, L("visual"))) kind = 4;
    switch (kind) {
    case 0:   /* sword */
        line(x + sz * 0.18f, y + sz * 0.82f, x + sz * 0.84f, y + sz * 0.16f, lw, rgb, a);
        line(x + sz * 0.16f, y + sz * 0.56f, x + sz * 0.44f, y + sz * 0.84f, lw, rgb, a);
        circle(x + sz * 0.16f, y + sz * 0.84f, sz * 0.09f, rgb, a);
        break;
    case 1:   /* fish */
        circle(cx - sz * 0.06f, cy, sz * 0.26f, rgb, a);
        circle(cx + sz * 0.10f, cy, sz * 0.20f, rgb, a);
        line(x + sz * 0.70f, cy, x + sz * 0.96f, cy - sz * 0.20f, lw, rgb, a);
        line(x + sz * 0.70f, cy, x + sz * 0.96f, cy + sz * 0.20f, lw, rgb, a);
        circle(cx - sz * 0.18f, cy - sz * 0.05f, sz * 0.05f, kSlab, a);
        break;
    case 2:   /* three dots */
        for (int i = 0; i < 3; i++) circle(x + sz * (0.2f + 0.3f * i), cy, sz * 0.10f, rgb, a);
        break;
    case 3:   /* layers */
        stroke(x + sz * 0.10f, y + sz * 0.30f, x + sz * 0.66f, y + sz * 0.86f, rgb, a, sz * 0.10f);
        fill(x + sz * 0.34f, y + sz * 0.10f, x + sz * 0.90f, y + sz * 0.66f, rgb, a, sz * 0.10f);
        break;
    default:  /* eye */
        circleOutline(cx, cy, sz * 0.42f, rgb, a);
        circleOutline(cx, cy, sz * 0.41f, rgb, a);
        circle(cx, cy, sz * 0.18f, rgb, a);
        break;
    }
}

static int findMod(uint64_t h) {
    if (!h) return -1;
    for (int i = 0; i < g_nmods; i++) if (g_mods[i].h == h) return i;
    return -1;
}

static void columnsDraw(Ctx c, float B) {
    float scale = S;
    const float tabH = 34.f * scale, headH = 46.f * scale, rowGapBase = 5.f * scale;
    const float padX = 10.f * scale, padY = 12.f * scale;
    const float round = (clampf((float) ST_ROUND, 0.f, 22.f) * 0.5f + 12.f) * scale;
    const float capRnd = 6.f * scale;
    const int clean = ST_COLSTYLE == 1;
    const float rowGap = clean ? 0.f : rowGapBase;
    const float nameFs = clean ? 18.f : 16.f;
    const float colW = K_COL_W * scale;
    const float rh = rowH();

    c.ink = kTxt; c.inkMid = kTxtDim; c.inkLo = mixc(kTxtDim, kSlab, 0.35f);
    c.tshadow = 0; c.glow = 0.f; c.colSlider = 1; c.clean = clean;

    gColTabFade += (1.f - gColTabFade) * clamp01(DT * 10.f);
    if (gColTabFade > 0.996f) gColTabFade = 1.f;
    float tabA = easeOutCubic(gColTabFade);
    float tabSlide = (1.f - tabA) * 10.f * scale;

    static const char* kTabs[] = { "Modules", "Settings" };
    const int kTabCount = 2;
    float tabFs = 15.f, tabPad = 22.f * scale, tabGap = 8.f * scale;
    float tabTextW[2]; float stripW = tabGap * (kTabCount - 1);
    for (int t = 0; t < kTabCount; t++) { tabTextW[t] = measure(1, tabFs, L(kTabs[t])); stripW += tabTextW[t] + 2.f * tabPad; }
    float stripX = (SW - stripW) * 0.5f, stripY = 14.f * B;
    float topY = stripY + tabH + 14.f * scale;   /* columns lay out under the default strip spot */

    /* draggable tab strip: press + move > 4px drags it, a plain click switches tab,
     * right-click puts it back. */
    gStripDX = clampf(gStripDX, -stripX - stripW * 0.6f, SW - stripX - stripW * 0.4f);
    gStripDY = clampf(gStripDY, -stripY, SH - stripY - tabH);
    stripX += gStripDX; stripY += gStripDY;
    if (gStripLastX > -1e29f && gPillX >= 0.f) gPillX += stripX - gStripLastX;
    gStripLastX = stripX;

    float tabR[2][4]; float tabTx = stripX;
    for (int t = 0; t < kTabCount; t++) {
        float w = tabTextW[t] + 2.f * tabPad;
        tabR[t][0] = tabTx; tabR[t][1] = stripY; tabR[t][2] = tabTx + w; tabR[t][3] = stripY + tabH;
        tabTx += w + tabGap;
    }
    float sR[4] = { stripX - 8.f * scale, stripY - 6.f * scale, stripX + stripW + 8.f * scale, stripY + tabH + 6.f * scale };
    int stripHov = (c.live && over(sR[0], sR[1], sR[2], sR[3])) || gStripPress;
    if (c.live) {
        if (!gStripPress && c.lmb && over(sR[0], sR[1], sR[2], sR[3]) && gColDrag < 0 && !gTabCardDrag) {
            gStripPress = 1; gStripMoved = 0; gStripPX = MX; gStripPY = MY; gStripBX = gStripDX; gStripBY = gStripDY;
            gStripTab = -1;
            for (int t = 0; t < kTabCount; t++) if (over(tabR[t][0], tabR[t][1], tabR[t][2], tabR[t][3])) gStripTab = t;
        }
        if (gStripPress) {
            if (MOUSEDOWN) {
                float mdx = MX - gStripPX, mdy = MY - gStripPY;
                if (!gStripMoved && mdx * mdx + mdy * mdy > (4.f * B) * (4.f * B)) gStripMoved = 1;
                if (gStripMoved) { gStripDX = gStripBX + mdx; gStripDY = gStripBY + mdy; }
            } else {
                if (!gStripMoved && gStripTab >= 0 && gStripTab != gColTab
                    && over(tabR[gStripTab][0], tabR[gStripTab][1], tabR[gStripTab][2], tabR[gStripTab][3])) {
                    gColTab = gStripTab; gColTabFade = 0.f; gColTabScroll = gColTabScrollT = 0.f;
                }
                gStripPress = 0; gStripMoved = 0;
            }
        }
        if (c.rmb && over(sR[0], sR[1], sR[2], sR[3])) { gStripDX = gStripDY = 0.f; }
    }

    if (gColTab == 0) {
        /* ================= MODULES: the category columns ================= */
        int ncol = g_ncats < MAXC ? g_ncats : MAXC;
        static int colRows[MAXC][MAX_COLROWS]; static float colNameW[MAXC][MAX_COLROWS]; int colN[MAXC];
        Str q; q.p = gSearch; q.n = gSearchLen;
        int openMi = findMod(gOpenMod), closeMi = findMod(gClosingMod);
        if (openMi < 0) gOpenMod = 0;
        if (closeMi < 0) gClosingMod = 0;
        for (int ci = 0; ci < ncol; ci++) {
            int n = 0;
            for (int k = 0; k < g_cats[ci].modCount && n < MAX_COLROWS; k++) {
                int mi = g_cats[ci].firstMod + k;
                colRows[ci][n] = mi; colNameW[ci][n] = measure(0, nameFs, g_mods[mi].name); n++;
            }
            for (int i = 1; i < n; i++) {   /* stable: width desc, then name */
                int v = colRows[ci][i]; float w = colNameW[ci][i]; int j = i - 1;
                while (j >= 0 && (colNameW[ci][j] < w || (colNameW[ci][j] == w && scmp(g_mods[colRows[ci][j]].name, g_mods[v].name) > 0))) {
                    colRows[ci][j + 1] = colRows[ci][j]; colNameW[ci][j + 1] = colNameW[ci][j]; j--;
                }
                colRows[ci][j + 1] = v; colNameW[ci][j + 1] = w;
            }
            colN[ci] = n;
            for (int i = 0; i < n; i++) {
                int mi = colRows[ci][i];
                Mod* m = &g_mods[mi];
                ModState* ms = modState(m->h);
                int hit = q.n == 0 || icontains(m->name, q);
                ms->searchAnim += ((hit ? 1.f : 0.f) - ms->searchAnim) * clamp01(DT * 13.f);
                if (ms->searchAnim < 0.002f) ms->searchAnim = 0.f;
                if (ms->searchAnim > 0.998f) ms->searchAnim = 1.f;
                ms->enableAnim = chase(ms->enableAnim, m->enabled ? 1.f : 0.f, 15.f);
                int isOpen = mi == openMi;
                ms->colAnim = chase(ms->colAnim, isOpen ? 1.f : 0.f, isOpen ? 12.f : 15.f);
                if (mi == openMi || mi == closeMi) for (int k = 0; k < m->setCount; k++) tickSet(m->firstSet + k, isOpen);
            }
        }
        if (gClosingMod == gOpenMod) { gClosingMod = 0; closeMi = -1; }
        if (closeMi >= 0 && modState(g_mods[closeMi].h)->colAnim <= 0.002f) { gClosingMod = 0; closeMi = -1; }

        float flyW = colW - 2.f * padX - 8.f * scale;
        float openNeed = openMi >= 0 ? flyList(&c, openMi, 0.f, 0.f, flyW, 0) : 0.f;
        float closeNeed = closeMi >= 0 ? flyList(&c, closeMi, 0.f, 0.f, flyW, 0) : 0.f;

        float contentH[MAXC];
        for (int i = 0; i < ncol; i++) {
            float h = 0.f;
            for (int r = 0; r < colN[i]; r++) {
                int mi = colRows[i][r];
                ModState* ms = modState(g_mods[mi].h);
                h += (rh + rowGap) * ms->searchAnim;
                if (mi == openMi) h += (openNeed + 6.f * scale) * easeOutCubic(clamp01(ms->colAnim));
                else if (mi == closeMi) h += (closeNeed + 6.f * scale) * easeOutCubic(clamp01(ms->colAnim));
            }
            contentH[i] = maxf(0.f, h - rowGap);
        }

        if (gColSSeen < 0.f || fabsf(gColSSeen - scale) > 0.001f || gColNSeen != ncol) {
            for (int i = 0; i < MAXC; i++) gColPlaced[i] = 0;
            gColSSeen = scale; gColNSeen = ncol; gColPanY = gColPanYT = 0.f;
        }
        float maxBody = maxf(60.f * B, SH - topY - 56.f * scale - headH - 2.f * padY);
        {
            int placedIdx[MAXC], placedTier[MAXC], nPlaced = 0, tier = 0;
            float curX = 0.f, curY = topY, tierH = 0.f;
            float wrapX = SW - 16.f * B;
            for (int i = 0; i < ncol; i++) {
                if (gColPlaced[i]) continue;
                if (nPlaced > 0 && curX + colW > wrapX) { tier++; curX = 0.f; curY += tierH + 26.f * B; tierH = 0.f; }
                gColX[i] = curX; gColY[i] = curY; gColPlaced[i] = 1;
                placedIdx[nPlaced] = i; placedTier[nPlaced] = tier; nPlaced++;
                curX += colW + 18.f * B;
                tierH = maxf(tierH, headH + 2.f * padY + minf(contentH[i], maxBody));
            }
            for (int t = 0; t <= tier && nPlaced > 0; t++) {
                float minX = 1e30f, maxX = -1e30f;
                for (int k = 0; k < nPlaced; k++) {
                    if (placedTier[k] != t) continue;
                    minX = minf(minX, gColX[placedIdx[k]]); maxX = maxf(maxX, gColX[placedIdx[k]] + colW);
                }
                if (minX > maxX) continue;
                float shift = (SW - (maxX - minX)) * 0.5f - minX;
                for (int k = 0; k < nPlaced; k++) if (placedTier[k] == t) gColX[placedIdx[k]] += shift;
            }
        }
        for (int i = 0; i < ncol; i++) {
            gColX[i] = clampf(gColX[i], -colW - 40.f * B, SW + 40.f * B);
            gColY[i] = clampf(gColY[i], -headH - 60.f * B, SH + 40.f * B);
        }

        float panelR[MAXC][4], bodyFrac[MAXC];
        for (int i = 0; i < ncol; i++) {
            float want = gColFolded[i] ? 0.f : contentH[i];
            gColBody[i] += (want - gColBody[i]) * clamp01(DT * (want > gColBody[i] ? 26.f : 20.f));
            if (fabsf(gColBody[i] - want) < 0.6f * B) gColBody[i] = want;
            bodyFrac[i] = contentH[i] > 0.f ? gColBody[i] / maxf(1.f * B, contentH[i]) : 0.f;
            float fw = gColFolded[i] ? 1.f : 0.f;
            gColFoldAnim[i] += (fw - gColFoldAnim[i]) * clamp01(DT * 13.f);
            if (fabsf(gColFoldAnim[i] - fw) < 0.004f) gColFoldAnim[i] = fw;
        }
        if (c.live && !stripHov && WHEEL != 0.f) gColPanYT += WHEEL * 64.f * scale;
        gColPanY += (gColPanYT - gColPanY) * clamp01(DT * 12.f);

        for (int i = 0; i < ncol; i++) {
            float oy = gColY[i] + tabSlide + gColPanY;
            float padBot = clean ? (padY * (1.f - bodyFrac[i]) + 3.f * scale * bodyFrac[i]) : padY * (1.f + bodyFrac[i]);
            panelR[i][0] = gColX[i]; panelR[i][1] = oy; panelR[i][2] = gColX[i] + colW; panelR[i][3] = oy + headH + gColBody[i] + padBot;
        }
        float gradAll[4] = { 1e30f, 1e30f, -1e30f, -1e30f };
        for (int i = 0; i < ncol; i++) {
            gradAll[0] = minf(gradAll[0], panelR[i][0]); gradAll[1] = minf(gradAll[1], panelR[i][1] + headH);
            gradAll[2] = maxf(gradAll[2], panelR[i][2]); gradAll[3] = maxf(gradAll[3], panelR[i][3]);
        }
        if (gradAll[2] - gradAll[0] < 1.f) { gradAll[0] = 0; gradAll[1] = 0; gradAll[2] = 1; gradAll[3] = 1; }
        c.hasSpace = 1; memcpy(c.sp, gradAll, sizeof gradAll);

        int flyCol = -1;
        for (int i = 0; i < ncol && flyCol < 0; i++)
            for (int r = 0; r < colN[i]; r++) if (colRows[i][r] == openMi || colRows[i][r] == closeMi) { flyCol = i; break; }
        int order[MAXC], nOrder = 0;
        for (int i = 0; i < ncol; i++) if (i != gColDrag && i != flyCol) order[nOrder++] = i;
        if (gColDrag >= 0 && gColDrag < ncol && gColDrag != flyCol) order[nOrder++] = gColDrag;
        if (flyCol >= 0) order[nOrder++] = flyCol;

        int topCol = -1;
        if (c.live) {
            for (int oi = 0; oi < nOrder; oi++) {
                int i = order[oi];
                float* pr = panelR[i];
                float trayTop = headH + (clean ? 1.5f * scale : padY * 0.5f);
                float bottom = gColFolded[i] ? pr[3] : maxf(pr[3], pr[1] + trayTop + contentH[i] + 3.f * scale);
                if (MX >= pr[0] && MY >= pr[1] && MX <= pr[2] && MY <= bottom) topCol = i;
            }
        }
        if (stripHov) topCol = -1;

        for (int oi = 0; oi < nOrder; oi++) {
            int i = order[oi];
            float* P = panelR[i];
            float a = c.a * tabA;
            if (a <= 0.004f) continue;
            float surface = clamp01(ST_OPACITY / 100.f);
            drawGlassCard(P[0], P[1], P[2], P[3], a, round);

            float hx0 = P[0], hy0 = P[1], hx1 = P[2], hy1 = P[1] + headH;
            int headHov = c.live && topCol == i && over(hx0, hy0, hx1, hy1);
            float hhov = hoverOf(hki("colhead", 0, i), headHov);
            int hc = mixc(kHead, 0xFFFFFF, 0.08f * hhov);
            if (clean) fillR(hx0, hy0, hx1, hy1, hc, 0.92f * a * surface, round, 1, 0);
            else gradV(hx0, hy0, hx1, hy1, hc, 0.95f * a * surface, mixc(kHead, kSlab, 0.65f), 0.95f * a * surface, round, 1, 0);
            {
                float tsz = 22.f;
                Str title = g_cats[i].name;
                float tw = measure(1, tsz, title);
                float gsz = 20.f * scale, glyphW = gsz + 9.f * scale;
                int gc = mixc(kTxt, ACCENT, 0.35f + 0.55f * hhov);
                drawCatIcon(i, title, hx0 + 13.f * scale, hy0 + (headH - gsz) * 0.5f, gsz, gc, a);
                float foldT = easeOutCubic(clamp01(gColFoldAnim[i]));
                float centeredX = hx0 + (hx1 - hx0 - tw) * 0.5f;
                float dockedX = hx0 + 13.f * scale + glyphW + 2.f * scale;
                txt(1, tsz, lerpf(centeredX, dockedX, foldT), hy0 + (headH - fh(tsz)) * 0.5f, title, kTxt, a, 0);
            }
            if (headHov && c.rmb) gColFolded[i] = !gColFolded[i];
            if (c.live && gColDrag < 0 && CLICKL && topCol == i && over(hx0, hy0, hx1, hy1)) {
                gColDrag = i; gColDragDX = MX - gColX[i]; gColDragDY = MY - (gColY[i] + gColPanY);
            }
            if (gColDrag == i) {
                if (MOUSEDOWN) { gColX[i] = MX - gColDragDX; gColY[i] = MY - gColDragDY - gColPanY; }
                else gColDrag = -1;
            }

            float tx0 = P[0] + padX, ty0 = hy1 + (clean ? 1.5f * scale : padY * 0.5f), tx1 = P[2] - padX;
            float laidBottom = ty0 + contentH[i];
            float clipBottom = gColFolded[i] ? ty0 + gColBody[i] : maxf(ty0 + gColBody[i], laidBottom);
            pushClip(P[0] + hair(), ty0, P[2] - hair(), maxf(ty0, clipBottom));

            int lastVis = -1;
            if (clean) for (int r = 0; r < colN[i]; r++) if (modState(g_mods[colRows[i][r]].h)->searchAnim > 0.5f) lastVis = r;

            float y = ty0;
            float rowInset = clean ? 0.f : 1.5f * scale;
            for (int r = 0; r < colN[i]; r++) {
                int mi = colRows[i][r];
                Mod* m = &g_mods[mi];
                ModState* ms = modState(m->h);
                float sA = ms->searchAnim;
                float capH = rh * sA;
                if (capH <= 1.f * B) { y += capH + rowGap * sA; continue; }
                int isOpen = mi == openMi;
                int isClosing = mi == closeMi && !isOpen;
                float bodyNeed = isOpen ? openNeed : (isClosing ? closeNeed : 0.f);
                float bodyH = (isOpen || isClosing) ? (bodyNeed + 6.f * scale) * easeOutCubic(clamp01(ms->colAnim)) : 0.f;
                float rx0 = tx0 + rowInset, ry0 = y, rx1 = tx1 - rowInset, ry1 = y + capH;
                int hov = c.live && topCol == i && over(rx0, ry0, rx1, ry1) && ry0 < clipBottom && ry1 > ty0;
                float hv = hoverOf(hk("crow", m->h), hov);
                float enA = isnan(ms->enableAnim) ? 0.f : ms->enableAnim;
                float enE = easeOutCubic(clamp01(enA));
                int dent = hov && MOUSEDOWN;
                if (hov) {
                    if (c.lmb) act(ACT_TOGGLE, mi, 0, 0, 0);
                    if (c.rmb) {
                        uint64_t prevOpen = gOpenMod;
                        gOpenMod = isOpen ? 0 : m->h;
                        if (prevOpen && prevOpen != gOpenMod) gClosingMod = prevOpen;
                    }
                }
                int hasFly = (isOpen || isClosing) && bodyH > 1.f;
                int isLast = r == lastVis && !hasFly;
                int nextEn = 0, prevEn = 0;
                if (!isLast)
                    for (int nj = r + 1; nj < colN[i]; nj++) {
                        ModState* ns = modState(g_mods[colRows[i][nj]].h);
                        if (ns->searchAnim <= 0.5f) continue;
                        nextEn = !isnan(ns->enableAnim) && ns->enableAnim > 0.02f; break;
                    }
                for (int pj = r - 1; pj >= 0; pj--) {
                    ModState* ps = modState(g_mods[colRows[i][pj]].h);
                    if (ps->searchAnim <= 0.5f) continue;
                    prevEn = !isnan(ps->enableAnim) && ps->enableAnim > 0.02f; break;
                }
                int joinDown = nextEn && enE > 0.02f && !hasFly;
                int joinUp = prevEn && enE > 0.02f;
                float joinH = joinDown ? (clean ? 3.f * scale : rowGap + 1.25f * scale) : 0.f;
                float fullRow[4] = { P[0] + hair(), ry0, P[2] - hair(), ry1 + joinH };
                drawRowMinimal(rx0, ry0, rx1, ry1, enE, hv, dent, a * sA, clean ? 0.f : capRnd, isOpen || isClosing, clean,
                               clean ? fullRow : 0, gradAll, isLast ? round : 0.f, clean, clean ? 0.f : joinH, clean ? 0 : joinUp);
                if (capH > fh(nameFs) + 1.5f * scale) {
                    float openE = easeOutCubic(clamp01(ms->colAnim));
                    float rowW = rx1 - rx0;
                    Str nm = elide(0, nameFs, m->name, rowW - 16.f * scale);
                    float nw = nm.n == m->name.n ? colNameW[i][r] : measure(0, nameFs, nm);
                    float cx = rx0 + (rowW - nw) * 0.5f;
                    float lx = rx0 + minf(12.f * scale, maxf(0.f, rowW - nw) * 0.5f);
                    float nx = lerpf(cx, lx, openE);
                    float ty = ry0 + (capH - fh(nameFs)) * 0.5f;
                    int nc = mixc(kTxt, 0xFFFFFF, 0.35f * openE + 0.4f * enE);
                    txt(0, nameFs, nx, ty, nm, nc, (0.88f + 0.12f * enA) * a * sA, 0);
                }
                if (hasFly) {
                    float openT = clamp01(ms->colAnim);
                    float bloom = 0.40f + 0.60f * easeOutCubic(clamp01(openT * 1.08f));
                    float inset = 2.f * scale;
                    float ax0 = rx0 + inset, ay0 = ry1 + 2.f * scale, ax1 = rx1 - inset;
                    Ctx bc = c;
                    bc.a = c.a * clamp01(openT * 1.6f) * tabA;
                    bc.colBody = 1;
                    bc.bloomK = bloom;
                    bc.bloomMid = ay0 + bodyH * 0.5f;
                    if (openT < 0.85f || topCol != i) { bc.live = 0; bc.lmb = 0; bc.rmb = 0; }
                    pushClip(P[0] + hair(), ay0, P[2] - hair(), ay0 + bodyH);
                    flyList(&bc, mi, ax0, ay0, ax1, 1);
                    popClip();
                }
                y += capH + bodyH + rowGap * sA;
            }
            popClip();
        }

        {
            Ctx sc = c;
            sc.a = c.a * tabA;
            float sFs = fh(18.f * 1.4f);
            drawSearchText(&sc, 0.f, SH - sFs - 30.f * scale, SW, 1.4f);
        }
    } else {
        /* ================= SETTINGS: one draggable glass card ================= */
        for (int k = 0; k < g_styleCount; k++) tickSet(g_styleFirst + k, 1);
        float cardW = minf(660.f * scale, SW - 16.f * B);
        float cardY0 = topY;
        float maxCardH = SH - cardY0 - 24.f * B;
        float innerW = cardW - 2.f * padX;
        float bodyH = styleList(&c, 0.f, 0.f, innerW, 0.f, 0.f, 0, 1.f);
        if (!gTabCardPlaced) { gTabCardX = (SW - cardW) * 0.5f; gTabCardY = cardY0; gTabCardPlaced = 1; }
        gTabCardX = clampf(gTabCardX, 8.f * B - cardW * 0.3f, maxf(8.f * B, SW - cardW * 0.7f));
        gTabCardY = clampf(gTabCardY, cardY0, maxf(cardY0, SH - 120.f * B));
        float viewH = minf(bodyH + 8.f * scale, maxCardH - headH - 2.f * padY);
        if (viewH < 40.f * B) viewH = 40.f * B;
        float maxScroll = maxf(0.f, bodyH - viewH);
        float kx0 = gTabCardX, ky0 = gTabCardY + tabSlide, kx1 = gTabCardX + cardW;
        float ky1 = ky0 + headH + 2.f * padY + viewH;
        float hy1 = ky0 + headH;
        if (c.live && !stripHov && over(kx0, ky0, kx1, ky1) && WHEEL != 0.f) gColTabScrollT -= WHEEL * 60.f * scale;
        gColTabScrollT = clampf(gColTabScrollT, 0.f, maxScroll);
        gColTabScroll += (gColTabScrollT - gColTabScroll) * clamp01(DT * 14.f);

        float a = c.a * tabA;
        float surface = clamp01(ST_OPACITY / 100.f);
        drawGlassCard(kx0, ky0, kx1, ky1, a, round);
        if (clean) fillR(kx0, ky0, kx1, hy1, kHead, 0.92f * a * surface, round, 1, 0);
        else gradV(kx0, ky0, kx1, hy1, kHead, 0.95f * a * surface, mixc(kHead, kSlab, 0.65f), 0.95f * a * surface, round, 1, 0);
        {
            float tsz = 18.f;
            Str title = L("Settings");
            float tw = measure(1, tsz, title);
            txt(1, tsz, kx0 + (kx1 - kx0 - tw) * 0.5f, ky0 + (headH - fh(tsz)) * 0.5f, title, kTxt, a, 0);
        }
        if (c.live && !stripHov && !gTabCardDrag && CLICKL && over(kx0, ky0, kx1, hy1)) {
            gTabCardDrag = 1; gTabCardDX = MX - gTabCardX; gTabCardDY = MY - gTabCardY;
        }
        if (gTabCardDrag) {
            if (MOUSEDOWN) { gTabCardX = MX - gTabCardDX; gTabCardY = MY - gTabCardDY; }
            else gTabCardDrag = 0;
        }
        float contentTop = ky0 + headH + padY;
        float cy0 = contentTop - 2.f * scale, cy1 = ky1 - 3.f * scale;
        Ctx cc = c;
        cc.a = a;
        if (stripHov) { cc.live = 0; cc.lmb = 0; cc.rmb = 0; }
        pushClip(kx0 + padX - 6.f * scale, cy0, kx1 - padX + 6.f * scale, cy1);
        styleList(&cc, kx0 + padX, contentTop - gColTabScroll, kx1 - padX, cy0, cy1, 1, easeOutCubic(gColTabFade));
        popClip();
        if (maxScroll > 1.f) {
            float railX = kx1 - 3.5f * scale;
            float t = gColTabScroll / maxScroll;
            float thumbH = maxf(24.f * scale, viewH * viewH / maxf(1.f, bodyH));
            float tyy = contentTop + t * (viewH - thumbH);
            fill(railX, tyy, railX + 2.f * scale, tyy + thumbH, 0xFFFFFF, 0.14f * a, 1.5f * scale);
        }
    }

    /* tab strip, drawn last so it owns overlapping hit tests */
    {
        float a = c.a;
        float surface = clamp01(ST_OPACITY / 100.f), shK = ST_SHADOWK / 100.f;
        float stripRR = (sR[3] - sR[1]) * 0.5f;
        if (ST_SHADOW && shK > 0.001f) shadowRect(sR[0], sR[1], sR[2], sR[3], stripRR, 24.f * scale, 0.45f * shK * a * surface * 0.85f);
        fill(sR[0], sR[1], sR[2], sR[3], kSlab, 0.72f * a * surface, stripRR);
        int at = gColTab < 0 ? 0 : (gColTab >= kTabCount ? kTabCount - 1 : gColTab);
        float* T = tabR[at];
        if (gPillX < 0.f) { gPillX = T[0]; gPillW = T[2] - T[0]; }
        float ch = clamp01(DT * 14.f);
        gPillX += (T[0] - gPillX) * ch;
        gPillW += ((T[2] - T[0]) - gPillW) * ch;
        float pillR = (T[3] - T[1]) * 0.5f;
        int acc0 = themed(0.f), acc1 = themed(64.f);
        if (clean) fill(gPillX, T[1], gPillX + gPillW, T[3], acc0, 0.85f * a, pillR);
        else {
            shadeDiag(gPillX, T[1], gPillX + gPillW, T[3], acc0, 0.92f * a, acc1, 0.92f * a, pillR, 1, 1);
            shadeDiag(gPillX, T[1], gPillX + gPillW, T[3], 0xFFFFFF, 0.16f * a, 0xFFFFFF, 0.f, pillR, 1, 1);
        }
        for (int t = 0; t < kTabCount; t++) {
            int active = gColTab == t;
            int hov = c.live && over(tabR[t][0], tabR[t][1], tabR[t][2], tabR[t][3]);
            float h = hoverOf(hki("coltab", 0, t), hov);
            if (h > 0.004f && !active) fill(tabR[t][0], tabR[t][1], tabR[t][2], tabR[t][3], 0xFFFFFF, 0.08f * h * a, pillR);
            int tc = active ? 0xFFFFFF : mixc(kTxtDim, kTxt, 0.25f + 0.75f * h);
            txt(active, tabFs, tabR[t][0] + (tabR[t][2] - tabR[t][0] - tabTextW[t]) * 0.5f,
                tabR[t][1] + (tabH - fh(tabFs)) * 0.5f, L(kTabs[t]), tc, a, 0);
        }
    }
}

/* ======================================================================== */
/* String editor modal                                                      */
/* ======================================================================== */
static void drawModal(void) {
    if (gStrEdit < 0 || gStrEdit >= g_nsets) return;
    Set* s = &g_sets[gStrEdit];
    float pw = 420.f * S, ph = 140.f * S;
    float mx0 = (SW - pw) * 0.5f, my0 = (SH - ph) * 0.5f, mx1 = mx0 + pw, my1 = my0 + ph;
    fill(-SW, -SH, SW * 2.f, SH * 2.f, 0x000000, 0.45f, 0.f);
    shadowRect(mx0, my0, mx1, my1, 14.f * S, 30.f * S, 0.9f * 0.95f);
    fill(mx0, my0, mx1, my1, K_PANEL, 0.99f, 14.f * S);
    stroke(mx0, my0, mx1, my1, 0xFFFFFF, 0.12f, 14.f * S);
    fillR(mx0, my0, mx1, my0 + 3.f * S, ACCENT, 1.f, 14.f * S * 0.25f, 1, 0);
    char* tb = g_tmp[g_tmpi++ & 7]; int tn = s->name.n < 500 ? s->name.n : 500;
    memcpy(tb, "Edit ", 5); memcpy(tb + 5, s->name.p, (size_t) tn);
    Str title; title.p = tb; title.n = tn + 5;
    txt(1, 17.f, mx0 + 20.f * S, my0 + 18.f * S, title, K_TEXT_HI, 1.f, 1);
    float bx = mx0 + 20.f * S, by = my0 + 56.f * S, bw = pw - 40.f * S, bh = 34.f * S;
    fill(bx, by, bx + bw, by + bh, 0xFFFFFF, 0.07f, 8.f * S);
    stroke(bx, by, bx + bw, by + bh, ACCENT, 0.5f, 8.f * S);
    pushClip(bx + 2.f * S, by, bx + bw - 2.f * S, by + bh);
    float fs = 14.5f;
    Str buf; buf.p = gEditBuf; buf.n = gEditLen;
    float bufW = measure(0, fs, buf);
    float tx = bx + 9.f * S - maxf(0.f, bufW - (bw - 24.f * S));
    float ty = by + (bh - fh(fs)) * 0.5f;
    txt(0, fs, tx, ty, buf, K_TEXT_HI, 1.f, 0);
    if ((NOW / 530) % 2 == 0) fill(tx + bufW + hair(), ty - hair(), tx + bufW + 2.f * hair(), ty + fh(fs) + hair(), K_TEXT_HI, 1.f, 0.f);
    popClip();
    txt(0, 12.5f, mx0 + 20.f * S, my1 - 26.f * S, L("Enter or Esc to close"), K_TEXT_LO, 1.f, 0);
}

/* ======================================================================== */
/* Model parsing                                                            */
/* ======================================================================== */
typedef struct { const char* p; int n, pos, bad; } Rd;
static int32_t rdi(Rd* r) {
    if (r->bad || r->pos + 4 > r->n) { r->bad = 1; return 0; }
    int32_t v; memcpy(&v, r->p + r->pos, 4); r->pos += 4; return v;
}
static Str rds(Rd* r) {
    Str s; s.p = ""; s.n = 0;
    int len = rdi(r);
    if (r->bad || len < 0 || r->pos + len > r->n) { r->bad = 1; return s; }
    s.p = r->p + r->pos; s.n = len; r->pos += len; return s;
}
static int readSet(Rd* r, uint64_t owner, int mod) {
    if (g_nsets >= MAX_SETS) { r->bad = 1; return -1; }
    Set* s = &g_sets[g_nsets];
    s->type = rdi(r); s->name = rds(r); s->v = rdi(r); s->min = rdi(r); s->max = rdi(r); s->str = rds(r);
    int no = rdi(r);
    if (no < 0 || no > 4096) { r->bad = 1; return -1; }
    s->firstOpt = g_nopts; s->nopts = 0;
    for (int k = 0; k < no; k++) {
        Str o = rds(r);
        if (g_nopts < MAX_OPTS) { g_opts[g_nopts++] = o; s->nopts++; }
    }
    s->mod = mod;
    s->h = (owner * 1099511628211ULL) ^ fnv(s->name.p, s->name.n) ^ ((uint64_t) s->type * 0x9E3779B97F4A7C15ULL);
    return g_nsets++;
}
static int parseModel(const char* p, int n) {
    Rd r; r.p = p; r.n = n; r.pos = 0; r.bad = 0;
    g_ncats = g_nmods = g_nsets = g_nopts = 0;
    g_version = rds(&r);
    int nc = rdi(&r);
    for (int ci = 0; ci < nc && !r.bad; ci++) {
        if (g_ncats >= MAX_CATS) { r.bad = 1; break; }
        Cat* c = &g_cats[g_ncats];
        c->name = rds(&r); c->firstMod = g_nmods; c->modCount = 0;
        int nm = rdi(&r);
        for (int mi = 0; mi < nm && !r.bad; mi++) {
            if (g_nmods >= MAX_MODS) { r.bad = 1; break; }
            Mod* m = &g_mods[g_nmods];
            m->name = rds(&r); m->enabled = rdi(&r); m->keybind = rdi(&r); m->keyName = rds(&r);
            m->cat = g_ncats; m->h = fnv(m->name.p, m->name.n);
            int ns = rdi(&r);
            m->firstSet = g_nsets; m->setCount = 0;
            for (int k = 0; k < ns && !r.bad; k++) if (readSet(&r, m->h, g_nmods) >= 0) m->setCount++;
            g_nmods++; c->modCount++;
        }
        g_ncats++;
    }
    int nst = rdi(&r);
    g_styleFirst = g_nsets; g_styleCount = 0;
    uint64_t sh = fnv("style", 5);
    for (int k = 0; k < nst && !r.bad; k++) if (readSet(&r, sh, -1) >= 0) g_styleCount++;
    return !r.bad;
}

/* ======================================================================== */
/* Input events                                                             */
/* ======================================================================== */
static void startClose(void) {
    if (gClosing) return;
    gClosing = 1;
    commitEdit();
    gBinding = -1; gDragging = 0; gSlider = 0; gColDrag = -1; gTabCardDrag = 0; gStripPress = 0; gStripMoved = 0;
}

static void handleEvents(const int32_t* ev, int n) {
    int swallowChars = 0;
    for (int i = 0; i < n; i++) {
        int type = ev[i * 2], v = ev[i * 2 + 1];
        if (gClosing) continue;
        if (type == EV_KEY) {
            swallowChars = 0;
            if (gBinding >= 0) {
                act(ACT_KEY, gBinding, v == K_ESC ? -1 : v, 0, 0);
                gBinding = -1;
                swallowChars = 1;
                continue;
            }
            if (gStrEdit >= 0) {
                if (v == K_ENTER || v == K_KP_ENTER || v == K_ESC) commitEdit();
                else if (v == K_BACKSPACE) gEditLen = u8back(gEditBuf, gEditLen);
                continue;
            }
            if (v == K_ESC) {
                if (gSearchLen > 0) { gSearchLen = 0; gRevealN = 0; continue; }
                startClose();
                continue;
            }
            if (v == K_BACKSPACE) feedSearchChar(0x08);
        } else if (type == EV_CHAR) {
            if (swallowChars) continue;
            if (gStrEdit >= 0) {
                if (v >= 0x20 && v != 0x7F && gEditLen + 4 < (int) sizeof gEditBuf) gEditLen += u8put(gEditBuf + gEditLen, v);
                continue;
            }
            feedSearchChar(v);
        }
    }
}

/* ======================================================================== */
/* Exports                                                                  */
/* ======================================================================== */
EXPORT int cg_version(void) { return CG_VERSION; }
EXPORT void cg_set_measure(MeasureFn f) { g_measure = f; clearWidths(); }
EXPORT int32_t* cg_cmds(void) { return g_cmd; }
EXPORT char* cg_strs(void) { return g_str; }
EXPORT int32_t* cg_acts(void) { return g_act; }
EXPORT char* cg_actstrs(void) { return g_actstr; }
EXPORT int32_t* cg_hdr(void) { return g_hdr; }

EXPORT void cg_open(void) {
    gOpen = 0.f; gClosing = 0; gAlpha = 0.f;
    gDragging = 0; gSlider = 0; gStrEdit = -1; gBinding = -1; gColDrag = -1; gTabCardDrag = 0; gStripPress = 0; gStripMoved = 0;
    gPillX = -1.f; gAnchorX = -1.f;
}

/* Commits a pending string edit (screen removed without the close animation). */
EXPORT int cg_commit(void) {
    g_nact = 0; g_nactstr = 0;
    commitEdit();
    gBinding = -1;
    return g_nact;
}

EXPORT int cg_frame(const int32_t* in, const char* model, int modelLen) {
    g_ncmd = 0; g_nstr = 0; g_nact = 0; g_nactstr = 0; g_nclip = 0;
    memset(g_hdr, 0, sizeof g_hdr);
    SW = bitsf(in[0]); SH = bitsf(in[1]); GS = bitsf(in[2]); DT = clampf(bitsf(in[3]), 0.f, 0.1f);
    RMX = bitsf(in[4]); RMY = bitsf(in[5]); WHEEL = bitsf(in[6]);
    int clickL = in[7], clickR = in[8], downL = in[9];
    NOW = (int64_t) (((uint64_t) (uint32_t) in[11] << 32) | (uint32_t) in[10]);
    int requestClose = in[12], nEv = in[13];
    const int32_t* st = in + 16;
    ST_THEME = st[0]; ST_FONT = st[1]; ST_BOLD = st[2]; ST_EASE = st[3]; ST_BLUR = st[4]; ST_DIM = st[5];
    ST_OPACITY = st[6]; ST_ROUND = st[7]; ST_ROWH = st[8]; ST_UISCALE = st[9]; ST_GLOW = st[10]; ST_SHADOW = st[11];
    ST_SHADOWK = st[12]; ST_CSPEED = st[13]; ST_TSHADOW = st[14]; ST_LAYOUT = st[15]; ST_COLSTYLE = st[16]; ST_ANIM = st[17];
    if (ST_THEME < 0 || ST_THEME >= NTHEMES) ST_THEME = 0;
    if (ST_ROWH < 20) ST_ROWH = 32;
    if (ST_UISCALE < 50) ST_UISCALE = 100;
    if (GS < 1.f) GS = 1.f;
    g_hdr[1] = fbits(1.f);

    if (!parseModel(model, modelLen)) return 0;
    if (ST_FONT != gLastFont || ST_BOLD != gLastBold || g_wn > MAP_CAP * 3 / 4) { clearWidths(); gLastFont = ST_FONT; gLastBold = ST_BOLD; }
    if (gStrEdit >= g_nsets) gStrEdit = -1;
    if (gBinding >= g_nmods) gBinding = -1;
    if (gCategory >= g_ncats) gCategory = -1;

    if (nEv > 64) nEv = 64;
    if (nEv < 0) nEv = 0;
    handleEvents(in + 40, nEv);
    if (requestClose) startClose();

    ACCENT = themed(0.f);
    int on = !gClosing;
    int bloomAnim = ST_ANIM == 1;
    float openRate = maxf(6.f, ST_EASE * 0.6f);
    float base = clamp01(DT * openRate);
    float step = on ? base : minf(1.f, base * (bloomAnim ? 1.15f : 2.4f));
    gOpen += ((on ? 1.f : 0.f) - gOpen) * step;
    gOpen = clamp01(gOpen);
    if (!on && gOpen < 0.004f) {
        gOpen = 0.f; gAlpha = 0.f;
        g_hdr[0] = 1; g_hdr[8] = g_nact;
        return 0;
    }
    if (on && gOpen > 0.996f) gOpen = 1.f;
    float gEase = ST_ANIM == 2 ? (on ? 1.f : gOpen) : easeOutBack(gOpen);
    float alpha = clamp01(gOpen <= 0.f ? 0.f : easeOutCubic(gOpen));
    gAlpha = alpha;

    CLICKL = clickL; CLICKR = clickR;
    MOUSEDOWN = downL || clickL;

    float UI = ST_UISCALE / 100.f;
    float restW = 0.f, restH = 0.f, pivotX, pivotY, B = 0.5f;
    if (ST_LAYOUT == 1) {
        B = minf(0.5f, maxf(SW / 1920.f, 0.30f));
        if (B < 0.05f) B = 0.05f;
        S = B * clampf(UI, 0.75f, 1.6f);
        pivotX = SW * 0.5f; pivotY = SH * 0.5f;
    } else {
        S = UI * minf(0.5f, (SW - 16.f) / K_PANEL_W);
        restW = K_PANEL_W * S;
        restH = minf(K_PANEL_H * S, SH - 20.f);
        if (!gPlaced) { gPanelX = (SW - restW) * 0.5f; gPanelY = (SH - restH) * 0.5f; gPlaced = 1; }
        gPanelX = clampf(gPanelX, -restW * 0.35f, SW - restW * 0.65f);
        gPanelY = clampf(gPanelY, 0.f, maxf(0.f, SH - K_HEAD_H * S));
        pivotX = gPanelX + restW * 0.5f; pivotY = gPanelY + restH * 0.5f;
    }
    float slideEase = on ? gEase : easeOutCubic(gOpen);
    float slide = (1.f - slideEase) * (ST_ANIM == 0 ? 48.f : 12.f) * S;
    float minZoom = bloomAnim ? 0.72f : 0.90f;
    float zoom;
    if (on) {
        float zoomEase = bloomAnim ? easeOutBack(gOpen) : easeOutCubic(gOpen);
        zoom = ST_ANIM == 2 ? 1.f : clampf(minZoom + (1.f - minZoom) * zoomEase, 0.75f, 1.06f);
    } else {
        zoom = powf(easeOutCubic(gOpen), 1.7f);
    }
    float inv = 1.f / maxf(0.01f, zoom);
    MX = pivotX + (RMX - pivotX) * inv;
    MY = pivotY + (RMY - slide - pivotY) * inv;
    ga = alpha;

    Ctx c; memset(&c, 0, sizeof c);
    c.a = 1.f;
    c.live = on && alpha > 0.55f && gStrEdit < 0;
    c.lmb = c.live && clickL;
    c.rmb = c.live && clickR;
    c.ink = INK; c.inkMid = INK_MID; c.inkLo = INK_LO; c.tshadow = ST_TSHADOW; c.glow = ST_GLOW / 100.f;
    c.bloomK = 1.f;

    if (ST_LAYOUT == 1) columnsDraw(c, B);
    else panelDraw(c, restW, restH);
    while (g_nclip > 0) popClip();
    drawModal();
    while (g_nclip > 0) popClip();

    ga = 1.f;
    g_hdr[0] = 0;
    g_hdr[1] = fbits(zoom);
    g_hdr[2] = fbits(pivotX);
    g_hdr[3] = fbits(pivotY);
    g_hdr[4] = fbits(slide);
    g_hdr[5] = fbits(ST_DIM / 100.f * alpha);
    g_hdr[6] = ST_BLUR && alpha > 0.05f;
    g_hdr[7] = g_ncmd;
    g_hdr[8] = g_nact;
    g_hdr[9] = g_nstr;
    return g_ncmd;
}
