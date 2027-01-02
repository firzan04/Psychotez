#pragma once

/**
 * The part of PDFium's public C interface that the reader uses. PDFium itself comes ready-made (see build.gradle.kts).
 * Names and values are those of fpdfview.h, fpdf_text.h and fpdf_edit.h in https://pdfium.googlesource.com/pdfium.
 */
extern "C" {
typedef struct fpdf_document_t__ *FPDF_DOCUMENT;
typedef struct fpdf_page_t__ *FPDF_PAGE;
typedef struct fpdf_textpage_t__ *FPDF_TEXTPAGE;
typedef struct fpdf_pageobject_t__ *FPDF_PAGEOBJECT;
typedef struct fpdf_pathsegment_t__ *FPDF_PATHSEGMENT;
typedef struct fpdf_bitmap_t__ *FPDF_BITMAP;
typedef int FPDF_BOOL;
typedef struct { float a, b, c, d, e, f; } FS_MATRIX;

void FPDF_InitLibrary();
FPDF_DOCUMENT FPDF_LoadDocument(const char *path, const char *password);
unsigned long FPDF_GetLastError();
int FPDF_GetPageCount(FPDF_DOCUMENT document);
void FPDF_CloseDocument(FPDF_DOCUMENT document);
FPDF_PAGE FPDF_LoadPage(FPDF_DOCUMENT document, int index);
float FPDF_GetPageWidthF(FPDF_PAGE page);
float FPDF_GetPageHeightF(FPDF_PAGE page);
void FPDF_ClosePage(FPDF_PAGE page);
FPDF_BITMAP FPDFBitmap_CreateEx(int width, int height, int format, void *first_scan, int stride);
FPDF_BOOL FPDFBitmap_FillRect(FPDF_BITMAP bitmap, int left, int top, int width, int height, unsigned long color);
void FPDF_RenderPageBitmap(FPDF_BITMAP bitmap, FPDF_PAGE page, int start_x, int start_y, int size_x, int size_y, int rotate, int flags);
void FPDFBitmap_Destroy(FPDF_BITMAP bitmap);

FPDF_TEXTPAGE FPDFText_LoadPage(FPDF_PAGE page);
void FPDFText_ClosePage(FPDF_TEXTPAGE text);
int FPDFText_CountChars(FPDF_TEXTPAGE text);
unsigned int FPDFText_GetUnicode(FPDF_TEXTPAGE text, int index);
int FPDFText_IsGenerated(FPDF_TEXTPAGE text, int index);
double FPDFText_GetFontSize(FPDF_TEXTPAGE text, int index);
unsigned long FPDFText_GetFontInfo(FPDF_TEXTPAGE text, int index, void *buffer, unsigned long length, int *flags);
FPDF_BOOL FPDFText_GetFillColor(FPDF_TEXTPAGE text, int index, unsigned int *r, unsigned int *g, unsigned int *b, unsigned int *a);
FPDF_BOOL FPDFText_GetCharBox(FPDF_TEXTPAGE text, int index, double *left, double *right, double *bottom, double *top);
FPDF_BOOL FPDFText_GetCharOrigin(FPDF_TEXTPAGE text, int index, double *x, double *y);

int FPDFPage_CountObjects(FPDF_PAGE page);
FPDF_PAGEOBJECT FPDFPage_GetObject(FPDF_PAGE page, int index);
int FPDFPageObj_GetType(FPDF_PAGEOBJECT object);
FPDF_BOOL FPDFPageObj_GetBounds(FPDF_PAGEOBJECT object, float *left, float *bottom, float *right, float *top);
FPDF_BOOL FPDFPageObj_GetMatrix(FPDF_PAGEOBJECT object, FS_MATRIX *matrix);
FPDF_BOOL FPDFPageObj_GetFillColor(FPDF_PAGEOBJECT object, unsigned int *r, unsigned int *g, unsigned int *b, unsigned int *a);
FPDF_BOOL FPDFPageObj_GetStrokeColor(FPDF_PAGEOBJECT object, unsigned int *r, unsigned int *g, unsigned int *b, unsigned int *a);
FPDF_BOOL FPDFPageObj_GetStrokeWidth(FPDF_PAGEOBJECT object, float *width);
int FPDFPageObj_GetDashCount(FPDF_PAGEOBJECT object);
FPDF_BOOL FPDFPageObj_GetDashArray(FPDF_PAGEOBJECT object, float *lengths, unsigned long count);
int FPDFFormObj_CountObjects(FPDF_PAGEOBJECT form);
FPDF_PAGEOBJECT FPDFFormObj_GetObject(FPDF_PAGEOBJECT form, unsigned long index);
FPDF_BOOL FPDFImageObj_GetImagePixelSize(FPDF_PAGEOBJECT image, unsigned int *width, unsigned int *height);
FPDF_BOOL FPDFPath_GetDrawMode(FPDF_PAGEOBJECT path, int *fill_mode, FPDF_BOOL *stroke);
int FPDFPath_CountSegments(FPDF_PAGEOBJECT path);
FPDF_PATHSEGMENT FPDFPath_GetPathSegment(FPDF_PAGEOBJECT path, int index);
FPDF_BOOL FPDFPathSegment_GetPoint(FPDF_PATHSEGMENT segment, float *x, float *y);
int FPDFPathSegment_GetType(FPDF_PATHSEGMENT segment);
FPDF_BOOL FPDFPathSegment_GetClose(FPDF_PATHSEGMENT segment);
}

constexpr int FPDF_PAGEOBJ_PATH = 2;
constexpr int FPDF_PAGEOBJ_IMAGE = 3;
constexpr int FPDF_PAGEOBJ_FORM = 5;
constexpr int FPDFBitmap_BGRx = 3;
constexpr int FPDF_REVERSE_BYTE_ORDER = 0x10;
