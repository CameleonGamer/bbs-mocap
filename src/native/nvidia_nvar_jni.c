#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>

#ifdef _WIN32

#define WIN32_LEAN_AND_MEAN
#include <windows.h>

/* ---- NvCVImage / NvAR ABI types (NVIDIA Maxine AR SDK, MIT header ABI) ---- */

typedef int NvCV_Status;
#define NVCV_SUCCESS 0

#define NVCV_BGR 5
#define NVCV_U8 1
#define NVCV_CHUNKY 0
#define NVCV_CPU 0
#define NVCV_GPU 1

typedef struct NvCVImage {
    unsigned int width;
    unsigned int height;
    int pitch;
    int pixelFormat;
    int componentType;
    unsigned char pixelBytes;
    unsigned char componentBytes;
    unsigned char numComponents;
    unsigned char planar;
    unsigned char gpuMem;
    unsigned char colorspace;
    unsigned char reserved[2];
    void *pixels;
    void *deletePtr;
    void (*deleteProc)(void *p);
    unsigned long long bufferBytes;
} NvCVImage;

typedef struct NvAR_Rect {
    float x, y, width, height;
} NvAR_Rect;

typedef struct NvAR_BBoxes {
    NvAR_Rect *boxes;
    uint8_t num_boxes;
    uint8_t max_boxes;
} NvAR_BBoxes;

typedef struct NvAR_Point2f {
    float x, y;
} NvAR_Point2f;

typedef struct NvAR_Point3f {
    float x, y, z;
} NvAR_Point3f;

typedef void* NvAR_FeatureHandle;
typedef void* CUstream;

typedef NvCV_Status (__cdecl *PFN_NvCVImage_Init)(
    NvCVImage*, unsigned int, unsigned int, int, void*, int, int, unsigned int, unsigned int);
typedef NvCV_Status (__cdecl *PFN_NvCVImage_Alloc)(
    NvCVImage*, unsigned int, unsigned int, int, int, unsigned int, unsigned int, unsigned int);
typedef void (__cdecl *PFN_NvCVImage_Dealloc)(NvCVImage*);
typedef NvCV_Status (__cdecl *PFN_NvCVImage_Transfer)(
    const NvCVImage*, NvCVImage*, float, CUstream, NvCVImage*);

typedef NvCV_Status (__cdecl *PFN_NvAR_Create)(const char*, NvAR_FeatureHandle*);
typedef NvCV_Status (__cdecl *PFN_NvAR_Destroy)(NvAR_FeatureHandle);
typedef NvCV_Status (__cdecl *PFN_NvAR_Load)(NvAR_FeatureHandle);
typedef NvCV_Status (__cdecl *PFN_NvAR_Run)(NvAR_FeatureHandle);
typedef NvCV_Status (__cdecl *PFN_NvAR_CudaStreamCreate)(CUstream*);
typedef NvCV_Status (__cdecl *PFN_NvAR_CudaStreamDestroy)(CUstream);
typedef NvCV_Status (__cdecl *PFN_NvAR_SetU32)(NvAR_FeatureHandle, const char*, unsigned int);
typedef NvCV_Status (__cdecl *PFN_NvAR_GetU32)(NvAR_FeatureHandle, const char*, unsigned int*);
typedef NvCV_Status (__cdecl *PFN_NvAR_SetString)(NvAR_FeatureHandle, const char*, const char*);
typedef NvCV_Status (__cdecl *PFN_NvAR_SetCudaStream)(NvAR_FeatureHandle, const char*, CUstream);
typedef NvCV_Status (__cdecl *PFN_NvAR_SetObject)(NvAR_FeatureHandle, const char*, void*, unsigned long);
typedef NvCV_Status (__cdecl *PFN_NvAR_SetF32Array)(NvAR_FeatureHandle, const char*, float*, int);

typedef struct NvApiTable {
    HMODULE hNvCV;
    HMODULE hNvAR;
    int loaded;
    char sdkDir[MAX_PATH];
    char modelDir[MAX_PATH];

    PFN_NvCVImage_Init pNvCVImage_Init;
    PFN_NvCVImage_Alloc pNvCVImage_Alloc;
    PFN_NvCVImage_Dealloc pNvCVImage_Dealloc;
    PFN_NvCVImage_Transfer pNvCVImage_Transfer;

    PFN_NvAR_Create pNvAR_Create;
    PFN_NvAR_Destroy pNvAR_Destroy;
    PFN_NvAR_Load pNvAR_Load;
    PFN_NvAR_Run pNvAR_Run;
    PFN_NvAR_CudaStreamCreate pNvAR_CudaStreamCreate;
    PFN_NvAR_CudaStreamDestroy pNvAR_CudaStreamDestroy;
    PFN_NvAR_SetU32 pNvAR_SetU32;
    PFN_NvAR_GetU32 pNvAR_GetU32;
    PFN_NvAR_SetString pNvAR_SetString;
    PFN_NvAR_SetCudaStream pNvAR_SetCudaStream;
    PFN_NvAR_SetObject pNvAR_SetObject;
    PFN_NvAR_SetF32Array pNvAR_SetF32Array;
} NvApiTable;

static NvApiTable g_nv = {0};

static int dir_exists(const char *path) {
    DWORD attr = GetFileAttributesA(path);
    return (attr != INVALID_FILE_ATTRIBUTES) && (attr & FILE_ATTRIBUTE_DIRECTORY);
}

static int file_exists(const char *path) {
    DWORD attr = GetFileAttributesA(path);
    return (attr != INVALID_FILE_ATTRIBUTES) && !(attr & FILE_ATTRIBUTE_DIRECTORY);
}

static void join_path(char *dst, size_t dstLen, const char *base, const char *sub) {
    size_t blen = strlen(base);
    if (blen > 0 && (base[blen - 1] == '\\' || base[blen - 1] == '/')) {
        snprintf(dst, dstLen, "%s%s", base, sub);
    } else {
        snprintf(dst, dstLen, "%s\\%s", base, sub);
    }
}

static int try_dir_for_sdk(const char *dir, char *outSdkDir, char *outModelDir) {
    char pPose[MAX_PATH], pCv[MAX_PATH], subBin[MAX_PATH];
    if (!dir || !dir[0] || !dir_exists(dir)) {
        return 0;
    }

    join_path(pPose, sizeof(pPose), dir, "nvARPose.dll");
    join_path(pCv, sizeof(pCv), dir, "NVCVImage.dll");
    if (file_exists(pPose) && file_exists(pCv)) {
        snprintf(outSdkDir, MAX_PATH, "%s", dir);
    } else {
        join_path(subBin, sizeof(subBin), dir, "bin");
        join_path(pPose, sizeof(pPose), subBin, "nvARPose.dll");
        join_path(pCv, sizeof(pCv), subBin, "NVCVImage.dll");
        if (file_exists(pPose) && file_exists(pCv)) {
            snprintf(outSdkDir, MAX_PATH, "%s", subBin);
        } else {
            return 0;
        }
    }

    /* Locate models subdir */
    char mCand[MAX_PATH];
    const char *envModels = getenv("NVAR_MODEL_DIR");
    if (envModels && envModels[0] && dir_exists(envModels)) {
        snprintf(outModelDir, MAX_PATH, "%s", envModels);
        return 1;
    }
    join_path(mCand, sizeof(mCand), dir, "models");
    if (dir_exists(mCand)) {
        snprintf(outModelDir, MAX_PATH, "%s", mCand);
        return 1;
    }
    join_path(mCand, sizeof(mCand), outSdkDir, "models");
    if (dir_exists(mCand)) {
        snprintf(outModelDir, MAX_PATH, "%s", mCand);
        return 1;
    }
    join_path(mCand, sizeof(mCand), outSdkDir, "..\\models");
    if (dir_exists(mCand)) {
        snprintf(outModelDir, MAX_PATH, "%s", mCand);
        return 1;
    }
    snprintf(outModelDir, MAX_PATH, "%s", dir);
    return 1;
}

static int find_sdk_dirs(char *outSdkDir, char *outModelDir) {
    char envBuf[MAX_PATH];
    char cand[MAX_PATH];

    if (GetEnvironmentVariableA("NV_AR_SDK_PATH", envBuf, sizeof(envBuf)) > 0) {
        if (try_dir_for_sdk(envBuf, outSdkDir, outModelDir)) return 1;
    }

    GetCurrentDirectoryA(sizeof(envBuf), envBuf);
    join_path(cand, sizeof(cand), envBuf, "config\\bbsmocap\\nvidia_ar_sdk");
    if (try_dir_for_sdk(cand, outSdkDir, outModelDir)) return 1;

    if (GetEnvironmentVariableA("ProgramFiles", envBuf, sizeof(envBuf)) > 0) {
        join_path(cand, sizeof(cand), envBuf, "NVIDIA Corporation\\NVIDIA AR SDK");
        if (try_dir_for_sdk(cand, outSdkDir, outModelDir)) return 1;
    }
    if (GetEnvironmentVariableA("ProgramData", envBuf, sizeof(envBuf)) > 0) {
        join_path(cand, sizeof(cand), envBuf, "NVIDIA Corporation\\NVIDIA AR SDK");
        if (try_dir_for_sdk(cand, outSdkDir, outModelDir)) return 1;
    }
    if (GetEnvironmentVariableA("ProgramFiles(x86)", envBuf, sizeof(envBuf)) > 0) {
        join_path(cand, sizeof(cand), envBuf, "NVIDIA Corporation\\NVIDIA AR SDK");
        if (try_dir_for_sdk(cand, outSdkDir, outModelDir)) return 1;
    }
    return 0;
}

static int ensure_api_loaded(void) {
    if (g_nv.loaded) {
        return 1;
    }

    char sdkDir[MAX_PATH] = {0};
    char modelDir[MAX_PATH] = {0};
    int hasDir = find_sdk_dirs(sdkDir, modelDir);

    HMODULE hCv = NULL;
    HMODULE hAr = NULL;

    if (hasDir) {
        char pCv[MAX_PATH], pAr[MAX_PATH];
        join_path(pCv, sizeof(pCv), sdkDir, "NVCVImage.dll");
        join_path(pAr, sizeof(pAr), sdkDir, "nvARPose.dll");
        SetDllDirectoryA(sdkDir);
        hCv = LoadLibraryExA(pCv, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
        if (hCv) {
            hAr = LoadLibraryExA(pAr, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
        }
        SetDllDirectoryA(NULL);
    } else {
        hCv = LoadLibraryA("NVCVImage.dll");
        if (hCv) {
            hAr = LoadLibraryA("nvARPose.dll");
        }
    }

    if (!hCv || !hAr) {
        if (hAr) FreeLibrary(hAr);
        if (hCv) FreeLibrary(hCv);
        return 0;
    }

#define LOAD_SYM(mod, field, type) \
    do { \
        g_nv.field = (type)GetProcAddress(mod, #field + 1); \
        if (!g_nv.field) { \
            FreeLibrary(hAr); FreeLibrary(hCv); memset(&g_nv, 0, sizeof(g_nv)); return 0; \
        } \
    } while (0)

    LOAD_SYM(hCv, pNvCVImage_Init, PFN_NvCVImage_Init);
    LOAD_SYM(hCv, pNvCVImage_Alloc, PFN_NvCVImage_Alloc);
    LOAD_SYM(hCv, pNvCVImage_Dealloc, PFN_NvCVImage_Dealloc);
    LOAD_SYM(hCv, pNvCVImage_Transfer, PFN_NvCVImage_Transfer);

    LOAD_SYM(hAr, pNvAR_Create, PFN_NvAR_Create);
    LOAD_SYM(hAr, pNvAR_Destroy, PFN_NvAR_Destroy);
    LOAD_SYM(hAr, pNvAR_Load, PFN_NvAR_Load);
    LOAD_SYM(hAr, pNvAR_Run, PFN_NvAR_Run);
    LOAD_SYM(hAr, pNvAR_CudaStreamCreate, PFN_NvAR_CudaStreamCreate);
    LOAD_SYM(hAr, pNvAR_CudaStreamDestroy, PFN_NvAR_CudaStreamDestroy);
    LOAD_SYM(hAr, pNvAR_SetU32, PFN_NvAR_SetU32);
    LOAD_SYM(hAr, pNvAR_GetU32, PFN_NvAR_GetU32);
    LOAD_SYM(hAr, pNvAR_SetString, PFN_NvAR_SetString);
    LOAD_SYM(hAr, pNvAR_SetCudaStream, PFN_NvAR_SetCudaStream);
    LOAD_SYM(hAr, pNvAR_SetObject, PFN_NvAR_SetObject);
    LOAD_SYM(hAr, pNvAR_SetF32Array, PFN_NvAR_SetF32Array);

#undef LOAD_SYM

    g_nv.hNvCV = hCv;
    g_nv.hNvAR = hAr;
    snprintf(g_nv.sdkDir, sizeof(g_nv.sdkDir), "%s", sdkDir);
    snprintf(g_nv.modelDir, sizeof(g_nv.modelDir), "%s", modelDir);
    g_nv.loaded = 1;
    return 1;
}

#define MAX_NV_KP 128
#define MAX_NV_BOXES 8

typedef struct NvMaxineSession {
    NvAR_FeatureHandle handle;
    CUstream stream;
    NvCVImage gpuImg;
    NvCVImage cpuImg;
    NvCVImage tmpImg;
    int width;
    int height;
    unsigned int numKeyPoints;
    NvAR_Rect bboxData[MAX_NV_BOXES];
    float bboxConf[MAX_NV_BOXES];
    NvAR_BBoxes bboxes;
    NvAR_Point2f kp2d[MAX_NV_KP];
    NvAR_Point3f kp3d[MAX_NV_KP];
    float kpConf[MAX_NV_KP];
} NvMaxineSession;

static int alloc_session_gpu_input(NvMaxineSession *s, int width, int height) {
    if (s->gpuImg.pixels != NULL) {
        g_nv.pNvCVImage_Dealloc(&s->gpuImg);
        memset(&s->gpuImg, 0, sizeof(s->gpuImg));
    }
    if (g_nv.pNvCVImage_Alloc(&s->gpuImg, (unsigned)width, (unsigned)height,
            NVCV_BGR, NVCV_U8, NVCV_CHUNKY, NVCV_GPU, 1) != NVCV_SUCCESS) {
        return 0;
    }
    if (g_nv.pNvAR_SetObject(s->handle, "NvAR_Parameter_Input_Image", &s->gpuImg,
            (unsigned long)sizeof(NvCVImage)) != NVCV_SUCCESS) {
        return 0;
    }
    s->width = width;
    s->height = height;
    return 1;
}

#endif /* _WIN32 */

JNIEXPORT jstring JNICALL
Java_com_bbsmocap_client_vision_NvidiaMaxinePoseEstimator_getGpuNameNative(JNIEnv *env, jclass cls) {
    (void)cls;
#ifdef _WIN32
    typedef int (__stdcall *PFN_cuInit)(unsigned int);
    typedef int (__stdcall *PFN_cuDeviceGet)(int*, int);
    typedef int (__stdcall *PFN_cuDeviceGetName)(char*, int, int);

    HMODULE hCuda = LoadLibraryA("nvcuda.dll");
    if (hCuda) {
        PFN_cuInit pInit = (PFN_cuInit)GetProcAddress(hCuda, "cuInit");
        PFN_cuDeviceGet pDev = (PFN_cuDeviceGet)GetProcAddress(hCuda, "cuDeviceGet");
        PFN_cuDeviceGetName pName = (PFN_cuDeviceGetName)GetProcAddress(hCuda, "cuDeviceGetName");
        if (pInit && pDev && pName && pInit(0) == 0) {
            int dev = 0;
            char name[256] = {0};
            if (pDev(&dev, 0) == 0 && pName(name, sizeof(name), dev) == 0 && name[0]) {
                FreeLibrary(hCuda);
                return (*env)->NewStringUTF(env, name);
            }
        }
        FreeLibrary(hCuda);
    }
#endif
    return (*env)->NewStringUTF(env, "");
}

JNIEXPORT jstring JNICALL
Java_com_bbsmocap_client_vision_NvidiaMaxinePoseEstimator_detectSdkPathNative(JNIEnv *env, jclass cls) {
    (void)cls;
#ifdef _WIN32
    char sdkDir[MAX_PATH] = {0};
    char modelDir[MAX_PATH] = {0};
    if (find_sdk_dirs(sdkDir, modelDir)) {
        return (*env)->NewStringUTF(env, sdkDir);
    }
    if (g_nv.loaded && g_nv.sdkDir[0]) {
        return (*env)->NewStringUTF(env, g_nv.sdkDir);
    }
#endif
    return (*env)->NewStringUTF(env, "");
}

JNIEXPORT jboolean JNICALL
Java_com_bbsmocap_client_vision_NvidiaMaxinePoseEstimator_isSdkAvailableNative(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
#ifdef _WIN32
    return ensure_api_loaded() ? JNI_TRUE : JNI_FALSE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jlong JNICALL
Java_com_bbsmocap_client_vision_NvidiaMaxinePoseEstimator_initNative(
    JNIEnv *env, jclass cls, jint width, jint height
) {
    (void)env;
    (void)cls;
#ifdef _WIN32
    if (!ensure_api_loaded()) {
        return 0;
    }

    NvMaxineSession *s = (NvMaxineSession*)calloc(1, sizeof(NvMaxineSession));
    if (!s) {
        return 0;
    }

    if (g_nv.pNvAR_CudaStreamCreate(&s->stream) != NVCV_SUCCESS) {
        free(s);
        return 0;
    }

    if (g_nv.sdkDir[0]) {
        SetDllDirectoryA(g_nv.sdkDir);
    }
    NvCV_Status st = g_nv.pNvAR_Create("BodyPoseEstimation", &s->handle);
    if (st != NVCV_SUCCESS || !s->handle) {
        SetDllDirectoryA(NULL);
        g_nv.pNvAR_CudaStreamDestroy(s->stream);
        free(s);
        return 0;
    }

    if (g_nv.modelDir[0]) {
        g_nv.pNvAR_SetString(s->handle, "NvAR_Parameter_Config_ModelDir", g_nv.modelDir);
    }
    g_nv.pNvAR_SetCudaStream(s->handle, "NvAR_Parameter_Config_CUDAStream", s->stream);
    g_nv.pNvAR_SetU32(s->handle, "NvAR_Parameter_Config_BatchSize", 1);
    g_nv.pNvAR_SetU32(s->handle, "NvAR_Parameter_Config_Mode", 0);
    g_nv.pNvAR_SetU32(s->handle, "NvAR_Parameter_Config_Temporal", 1);
    g_nv.pNvAR_SetU32(s->handle, "NvAR_Parameter_Config_UseCudaGraph", 1);

    st = g_nv.pNvAR_Load(s->handle);
    SetDllDirectoryA(NULL);
    if (st != NVCV_SUCCESS) {
        g_nv.pNvAR_Destroy(s->handle);
        g_nv.pNvAR_CudaStreamDestroy(s->stream);
        free(s);
        return 0;
    }

    s->numKeyPoints = 34;
    g_nv.pNvAR_GetU32(s->handle, "NvAR_Parameter_Config_NumKeyPoints", &s->numKeyPoints);
    if (s->numKeyPoints == 0 || s->numKeyPoints > MAX_NV_KP) {
        g_nv.pNvAR_Destroy(s->handle);
        g_nv.pNvAR_CudaStreamDestroy(s->stream);
        free(s);
        return 0;
    }

    if (!alloc_session_gpu_input(s, width > 0 ? width : 640, height > 0 ? height : 480)) {
        g_nv.pNvAR_Destroy(s->handle);
        g_nv.pNvAR_CudaStreamDestroy(s->stream);
        free(s);
        return 0;
    }

    s->bboxes.boxes = s->bboxData;
    s->bboxes.max_boxes = MAX_NV_BOXES;
    s->bboxes.num_boxes = 0;

    g_nv.pNvAR_SetObject(s->handle, "NvAR_Parameter_Output_KeyPoints", s->kp2d,
        (unsigned long)sizeof(NvAR_Point2f));
    g_nv.pNvAR_SetObject(s->handle, "NvAR_Parameter_Output_KeyPoints3D", s->kp3d,
        (unsigned long)sizeof(NvAR_Point3f));
    g_nv.pNvAR_SetF32Array(s->handle, "NvAR_Parameter_Output_KeyPointsConfidence", s->kpConf,
        (int)s->numKeyPoints);
    g_nv.pNvAR_SetObject(s->handle, "NvAR_Parameter_Output_BoundingBoxes", &s->bboxes,
        (unsigned long)sizeof(NvAR_BBoxes));
    g_nv.pNvAR_SetF32Array(s->handle, "NvAR_Parameter_Output_BoundingBoxesConfidence", s->bboxConf,
        MAX_NV_BOXES);

    return (jlong)(uintptr_t)s;
#else
    (void)width;
    (void)height;
    return 0;
#endif
}

JNIEXPORT jboolean JNICALL
Java_com_bbsmocap_client_vision_NvidiaMaxinePoseEstimator_processBgrNative(
    JNIEnv *env, jclass cls, jlong ptr, jbyteArray bgrBytes, jint width, jint height,
    jfloatArray outKp2d, jfloatArray outKp3d, jfloatArray outConf, jfloatArray outBbox, jintArray outMeta
) {
    (void)cls;
#ifdef _WIN32
    NvMaxineSession *s = (NvMaxineSession*)(uintptr_t)ptr;
    if (!s || !g_nv.loaded || !bgrBytes || width <= 0 || height <= 0) {
        return JNI_FALSE;
    }

    if (s->width != width || s->height != height) {
        if (!alloc_session_gpu_input(s, width, height)) {
            return JNI_FALSE;
        }
    }

    jsize byteLen = (*env)->GetArrayLength(env, bgrBytes);
    if (byteLen < width * height * 3) {
        return JNI_FALSE;
    }

    jbyte *bytes = (*env)->GetByteArrayElements(env, bgrBytes, NULL);
    if (!bytes) {
        return JNI_FALSE;
    }

    memset(&s->cpuImg, 0, sizeof(s->cpuImg));
    g_nv.pNvCVImage_Init(&s->cpuImg, (unsigned)width, (unsigned)height, width * 3,
        (void*)bytes, NVCV_BGR, NVCV_U8, NVCV_CHUNKY, NVCV_CPU);
    NvCV_Status st = g_nv.pNvCVImage_Transfer(&s->cpuImg, &s->gpuImg, 1.0f, s->stream, &s->tmpImg);
    (*env)->ReleaseByteArrayElements(env, bgrBytes, bytes, JNI_ABORT);

    if (st != NVCV_SUCCESS) {
        return JNI_FALSE;
    }

    s->bboxes.num_boxes = 0;
    st = g_nv.pNvAR_Run(s->handle);
    if (st != NVCV_SUCCESS || s->bboxes.num_boxes == 0) {
        return JNI_FALSE;
    }

    /* Copy first (primary) tracked subject; numKeyPoints expected 34 */
    unsigned int kps = s->numKeyPoints;
    jfloat kp2Buf[MAX_NV_KP * 2];
    jfloat kp3Buf[MAX_NV_KP * 3];
    for (unsigned int i = 0; i < kps; i++) {
        kp2Buf[i * 2] = s->kp2d[i].x;
        kp2Buf[i * 2 + 1] = s->kp2d[i].y;
        kp3Buf[i * 3] = s->kp3d[i].x;
        kp3Buf[i * 3 + 1] = s->kp3d[i].y;
        kp3Buf[i * 3 + 2] = s->kp3d[i].z;
    }
    (*env)->SetFloatArrayRegion(env, outKp2d, 0, (jsize)(kps * 2), kp2Buf);
    (*env)->SetFloatArrayRegion(env, outKp3d, 0, (jsize)(kps * 3), kp3Buf);
    (*env)->SetFloatArrayRegion(env, outConf, 0, (jsize)kps, s->kpConf);

    jfloat boxBuf[5] = {
        s->bboxData[0].x, s->bboxData[0].y,
        s->bboxData[0].width, s->bboxData[0].height,
        s->bboxConf[0]
    };
    (*env)->SetFloatArrayRegion(env, outBbox, 0, 5, boxBuf);

    jint metaBuf[2] = { (jint)s->bboxes.num_boxes, (jint)kps };
    (*env)->SetIntArrayRegion(env, outMeta, 0, 2, metaBuf);
    return JNI_TRUE;
#else
    (void)env; (void)ptr; (void)bgrBytes; (void)width; (void)height;
    (void)outKp2d; (void)outKp3d; (void)outConf; (void)outBbox; (void)outMeta;
    return JNI_FALSE;
#endif
}

JNIEXPORT void JNICALL
Java_com_bbsmocap_client_vision_NvidiaMaxinePoseEstimator_shutdownNative(JNIEnv *env, jclass cls, jlong ptr) {
    (void)env;
    (void)cls;
#ifdef _WIN32
    NvMaxineSession *s = (NvMaxineSession*)(uintptr_t)ptr;
    if (!s) {
        return;
    }
    if (g_nv.loaded) {
        if (s->gpuImg.pixels) g_nv.pNvCVImage_Dealloc(&s->gpuImg);
        if (s->tmpImg.pixels) g_nv.pNvCVImage_Dealloc(&s->tmpImg);
        if (s->handle) g_nv.pNvAR_Destroy(s->handle);
        if (s->stream) g_nv.pNvAR_CudaStreamDestroy(s->stream);
    }
    free(s);
#else
    (void)ptr;
#endif
}
