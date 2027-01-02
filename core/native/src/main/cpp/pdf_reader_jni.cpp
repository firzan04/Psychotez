#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "jni_support.h"
#include "pdfium_api.h"

using namespace assessforge;

namespace {

// PDFium is not thread-safe, not even between two documents.
std::mutex g_pdfium;

FS_MATRIX multiply(const FS_MATRIX &m, const FS_MATRIX &n) {  // first m, then n
    return {m.a * n.a + m.b * n.c,       m.a * n.b + m.b * n.d,       m.c * n.a + m.d * n.c,
            m.c * n.b + m.d * n.d,       m.e * n.a + m.f * n.c + n.e, m.e * n.b + m.f * n.d + n.f};
}

jint rgb(unsigned r, unsigned g, unsigned b) { return static_cast<jint>((r << 16) | (g << 8) | b); }

struct Drawings {
    std::vector<jint> path_ints;       // fill colour or -1, stroke colour or -1, first segment, number of segments
    std::vector<jfloat> path_floats;   // left, bottom, right, top, stroke width, dash, gap
    std::vector<jbyte> segment_types;  // 0 line, 1 curve point, 2 move; +4 closes the figure
    std::vector<jfloat> segment_points;
    std::vector<jfloat> images;  // left, bottom, right, top, pixels wide, pixels high
};

void collect(FPDF_PAGEOBJECT object, const FS_MATRIX &outer, int depth, Drawings &out) {
    const int type = FPDFPageObj_GetType(object);
    FS_MATRIX own{1, 0, 0, 1, 0, 0};
    FPDFPageObj_GetMatrix(object, &own);
    const FS_MATRIX matrix = multiply(own, outer);

    if (type == FPDF_PAGEOBJ_FORM) {
        if (depth > 8) return;
        const int count = FPDFFormObj_CountObjects(object);
        for (int i = 0; i < count; i++) collect(FPDFFormObj_GetObject(object, static_cast<unsigned long>(i)), matrix, depth + 1, out);
        return;
    }
    if (type != FPDF_PAGEOBJ_PATH && type != FPDF_PAGEOBJ_IMAGE) return;

    float l = 0, b = 0, r = 0, t = 0;
    if (!FPDFPageObj_GetBounds(object, &l, &b, &r, &t)) return;
    // The box is given inside the form that holds the object.
    float x0 = INFINITY, y0 = INFINITY, x1 = -INFINITY, y1 = -INFINITY;
    for (int corner = 0; corner < 4; corner++) {
        const float x = (corner & 1) ? r : l, y = (corner & 2) ? t : b;
        const float px = outer.a * x + outer.c * y + outer.e, py = outer.b * x + outer.d * y + outer.f;
        x0 = std::fmin(x0, px), x1 = std::fmax(x1, px), y0 = std::fmin(y0, py), y1 = std::fmax(y1, py);
    }

    if (type == FPDF_PAGEOBJ_IMAGE) {
        unsigned width = 0, height = 0;
        FPDFImageObj_GetImagePixelSize(object, &width, &height);
        for (float value : {x0, y0, x1, y1, static_cast<float>(width), static_cast<float>(height)}) out.images.push_back(value);
        return;
    }

    int fill = 0;
    FPDF_BOOL stroke = 0;
    FPDFPath_GetDrawMode(object, &fill, &stroke);
    unsigned red = 0, green = 0, blue = 0, alpha = 0;
    jint fill_color = -1, stroke_color = -1;
    if (fill != 0 && FPDFPageObj_GetFillColor(object, &red, &green, &blue, &alpha) && alpha > 0) fill_color = rgb(red, green, blue);
    if (stroke && FPDFPageObj_GetStrokeColor(object, &red, &green, &blue, &alpha) && alpha > 0) stroke_color = rgb(red, green, blue);
    float width = 0;
    FPDFPageObj_GetStrokeWidth(object, &width);
    const float size = std::sqrt(std::fabs(matrix.a * matrix.d - matrix.b * matrix.c));
    width *= size;
    std::vector<float> dashes(static_cast<size_t>(std::max(0, FPDFPageObj_GetDashCount(object))));
    if (dashes.empty() || !FPDFPageObj_GetDashArray(object, dashes.data(), dashes.size())) dashes = {0, 0};

    const int segments = FPDFPath_CountSegments(object);
    for (jint value : {fill_color, stroke_color, static_cast<jint>(out.segment_types.size()), static_cast<jint>(segments)}) out.path_ints.push_back(value);
    for (float value : {x0, y0, x1, y1, width, dashes.front() * size, dashes.back() * size}) out.path_floats.push_back(value);
    for (int i = 0; i < segments; i++) {
        FPDF_PATHSEGMENT segment = FPDFPath_GetPathSegment(object, i);
        float x = 0, y = 0;
        FPDFPathSegment_GetPoint(segment, &x, &y);
        out.segment_types.push_back(static_cast<jbyte>(FPDFPathSegment_GetType(segment) + (FPDFPathSegment_GetClose(segment) ? 4 : 0)));
        out.segment_points.push_back(matrix.a * x + matrix.c * y + matrix.e);
        out.segment_points.push_back(matrix.b * x + matrix.d * y + matrix.f);
    }
}

jintArray ints(JNIEnv *env, const std::vector<jint> &values) {
    jintArray out = env->NewIntArray(static_cast<jsize>(values.size()));
    if (out != nullptr) env->SetIntArrayRegion(out, 0, static_cast<jsize>(values.size()), values.data());
    return out;
}

jfloatArray floats(JNIEnv *env, const std::vector<jfloat> &values) {
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(values.size()));
    if (out != nullptr) env->SetFloatArrayRegion(out, 0, static_cast<jsize>(values.size()), values.data());
    return out;
}

struct Page {
    FPDF_PAGE page;
    explicit Page(FPDF_DOCUMENT document, int index) : page(FPDF_LoadPage(document, index)) {
        if (page == nullptr) throw std::runtime_error("PDFium cannot open page " + std::to_string(index + 1));
    }
    ~Page() { FPDF_ClosePage(page); }
};

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *) {
    std::lock_guard<std::mutex> lock(g_pdfium);
    FPDF_InitLibrary();
    return JNI_VERSION_1_6;
}

/** Returns a pointer, or the negative error number of PDFium: -3 not a PDF, -4 needs a password. */
extern "C" JNIEXPORT jlong JNICALL Java_com_assessforge_proedge_core_nativeai_PdfReader_nativeOpen(JNIEnv *env, jclass, jbyteArray path, jbyteArray password) {
    std::lock_guard<std::mutex> lock(g_pdfium);
    const std::string file = to_string(env, path), secret = to_string(env, password);
    FPDF_DOCUMENT document = FPDF_LoadDocument(file.c_str(), password == nullptr ? nullptr : secret.c_str());
    if (document != nullptr) return static_cast<jlong>(reinterpret_cast<intptr_t>(document));
    const auto error = static_cast<jlong>(FPDF_GetLastError());
    return error == 0 ? -1 : -error;
}

extern "C" JNIEXPORT jint JNICALL Java_com_assessforge_proedge_core_nativeai_PdfReader_nativePageCount(JNIEnv *, jclass, jlong document) {
    std::lock_guard<std::mutex> lock(g_pdfium);
    return FPDF_GetPageCount(reinterpret_cast<FPDF_DOCUMENT>(static_cast<intptr_t>(document)));
}

extern "C" JNIEXPORT void JNICALL Java_com_assessforge_proedge_core_nativeai_PdfReader_nativeClose(JNIEnv *, jclass, jlong document) {
    std::lock_guard<std::mutex> lock(g_pdfium);
    FPDF_CloseDocument(reinterpret_cast<FPDF_DOCUMENT>(static_cast<intptr_t>(document)));
}

/** Everything about one page in one call. The order of the arrays is explained in PdfReader.kt. */
extern "C" JNIEXPORT jobjectArray JNICALL Java_com_assessforge_proedge_core_nativeai_PdfReader_nativeRead(JNIEnv *env, jclass, jlong document, jint index) {
    return guarded<jobjectArray>(env, nullptr, [&]() -> jobjectArray {
        std::lock_guard<std::mutex> lock(g_pdfium);
        Page holder(reinterpret_cast<FPDF_DOCUMENT>(static_cast<intptr_t>(document)), index);
        FPDF_PAGE page = holder.page;

        std::vector<jint> chars;     // character, font number, colour, 1 when PDFium added it
        std::vector<jfloat> places;  // left, bottom, right, top, origin x, origin y, size
        std::string fonts;           // names, one per line
        std::unordered_map<std::string, jint> font_numbers;
        FPDF_TEXTPAGE text = FPDFText_LoadPage(page);
        const int count = text == nullptr ? 0 : FPDFText_CountChars(text);
        chars.reserve(static_cast<size_t>(count) * 4);
        places.reserve(static_cast<size_t>(count) * 7);
        for (int i = 0; i < count; i++) {
            char name[256] = {0};
            int flags = 0;
            FPDFText_GetFontInfo(text, i, name, sizeof(name) - 1, &flags);
            const auto known = font_numbers.emplace(name, static_cast<jint>(font_numbers.size()));
            if (known.second) fonts += std::string(name) + "\n";
            unsigned r = 0, g = 0, b = 0, a = 0;
            FPDFText_GetFillColor(text, i, &r, &g, &b, &a);
            for (jint value : {static_cast<jint>(FPDFText_GetUnicode(text, i)), known.first->second, rgb(r, g, b), FPDFText_IsGenerated(text, i) == 1 ? 1 : 0}) chars.push_back(value);
            double left = 0, right = 0, bottom = 0, top = 0, x = 0, y = 0;
            FPDFText_GetCharBox(text, i, &left, &right, &bottom, &top);
            FPDFText_GetCharOrigin(text, i, &x, &y);
            for (double value : {left, bottom, right, top, x, y, FPDFText_GetFontSize(text, i)}) places.push_back(static_cast<jfloat>(value));
        }
        if (text != nullptr) FPDFText_ClosePage(text);

        Drawings drawings;
        const int objects = FPDFPage_CountObjects(page);
        for (int i = 0; i < objects; i++) collect(FPDFPage_GetObject(page, i), {1, 0, 0, 1, 0, 0}, 0, drawings);

        jobjectArray out = env->NewObjectArray(9, env->FindClass("java/lang/Object"), nullptr);
        if (out == nullptr) return nullptr;
        jbyteArray types = env->NewByteArray(static_cast<jsize>(drawings.segment_types.size()));
        if (types == nullptr) return nullptr;
        env->SetByteArrayRegion(types, 0, static_cast<jsize>(drawings.segment_types.size()), drawings.segment_types.data());
        const jobject parts[] = {floats(env, {FPDF_GetPageWidthF(page), FPDF_GetPageHeightF(page)}), ints(env, chars), floats(env, places), to_bytes(env, fonts),
                                 ints(env, drawings.path_ints), floats(env, drawings.path_floats), types, floats(env, drawings.segment_points), floats(env, drawings.images)};
        for (jsize i = 0; i < 9; i++) env->SetObjectArrayElement(out, i, parts[i]);
        return out;
    });
}

/** Draws a part of a page. Coordinates are pixels of the whole page drawn at `scale` pixels per point, from the top left. */
extern "C" JNIEXPORT jintArray JNICALL Java_com_assessforge_proedge_core_nativeai_PdfReader_nativeRender(
    JNIEnv *env, jclass, jlong document, jint index, jfloat scale, jint left, jint top, jint width, jint height) {
    return guarded<jintArray>(env, nullptr, [&]() -> jintArray {
        std::lock_guard<std::mutex> lock(g_pdfium);
        Page holder(reinterpret_cast<FPDF_DOCUMENT>(static_cast<intptr_t>(document)), index);
        std::vector<uint32_t> pixels(static_cast<size_t>(width) * static_cast<size_t>(height));
        FPDF_BITMAP bitmap = FPDFBitmap_CreateEx(width, height, FPDFBitmap_BGRx, pixels.data(), width * 4);
        if (bitmap == nullptr) throw std::runtime_error("PDFium has no memory for the picture");
        FPDFBitmap_FillRect(bitmap, 0, 0, width, height, 0xFFFFFFFFul);
        FPDF_RenderPageBitmap(bitmap, holder.page, -left, -top, static_cast<int>(std::lround(FPDF_GetPageWidthF(holder.page) * scale)),
                              static_cast<int>(std::lround(FPDF_GetPageHeightF(holder.page) * scale)), 0, 0);
        FPDFBitmap_Destroy(bitmap);
        for (uint32_t &pixel : pixels) pixel |= 0xFF000000u;  // blue, green, red, unused = 0xAARRGGBB on a little-endian processor
        jintArray out = env->NewIntArray(static_cast<jsize>(pixels.size()));
        if (out != nullptr) env->SetIntArrayRegion(out, 0, static_cast<jsize>(pixels.size()), reinterpret_cast<const jint *>(pixels.data()));
        return out;
    });
}
