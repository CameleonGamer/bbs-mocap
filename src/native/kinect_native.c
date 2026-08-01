#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#define KINECT_W 640
#define KINECT_H 480
#define RGB_BYTES (KINECT_W * KINECT_H * 3)
#define DEPTH_PIXELS (KINECT_W * KINECT_H)

#ifdef _WIN32

#include <windows.h>
#include <objbase.h>
#include <pshpack8.h>

typedef CRITICAL_SECTION kmutex_t;
typedef HANDLE kthread_t;
#define KMUTEX_INIT(m) InitializeCriticalSection(&(m))
#define KMUTEX_LOCK(m) EnterCriticalSection(&(m))
#define KMUTEX_UNLOCK(m) LeaveCriticalSection(&(m))
#define KMUTEX_DESTROY(m) DeleteCriticalSection(&(m))

/* ---------- 1. Microsoft Kinect SDK v1.8 (Kinect10.dll) runtime COM/C ABI ---------- */

#define NUI_INITIALIZE_FLAG_USES_COLOR 0x00000002
#define NUI_INITIALIZE_FLAG_USES_DEPTH 0x00000020
#define S_NUI_INITIALIZING ((HRESULT)0x03010001L)
#define NUI_IMAGE_PLAYER_INDEX_SHIFT 3

typedef enum _NUI_IMAGE_TYPE {
    NUI_IMAGE_TYPE_DEPTH_AND_PLAYER_INDEX = 0,
    NUI_IMAGE_TYPE_COLOR = 1,
    NUI_IMAGE_TYPE_COLOR_YUV = 2,
    NUI_IMAGE_TYPE_COLOR_RAW_YUV = 3,
    NUI_IMAGE_TYPE_DEPTH = 4
} NUI_IMAGE_TYPE;

typedef enum _NUI_IMAGE_RESOLUTION {
    NUI_IMAGE_RESOLUTION_INVALID = -1,
    NUI_IMAGE_RESOLUTION_80x60 = 0,
    NUI_IMAGE_RESOLUTION_320x240 = 1,
    NUI_IMAGE_RESOLUTION_640x480 = 2,
    NUI_IMAGE_RESOLUTION_1280x960 = 3
} NUI_IMAGE_RESOLUTION;

typedef struct _NUI_IMAGE_VIEW_AREA {
    int eDigitalZoom;
    LONG lCenterX;
    LONG lCenterY;
} NUI_IMAGE_VIEW_AREA;

typedef struct _NUI_LOCKED_RECT {
    INT Pitch;
    INT size;
    BYTE *pBits;
} NUI_LOCKED_RECT;

typedef struct _NUI_SURFACE_DESC {
    UINT Width;
    UINT Height;
} NUI_SURFACE_DESC;

typedef struct _NUI_DEPTH_IMAGE_PIXEL {
    USHORT playerIndex;
    USHORT depth;
} NUI_DEPTH_IMAGE_PIXEL;

typedef struct INuiFrameTexture INuiFrameTexture;
typedef struct INuiSensor INuiSensor;

typedef struct _NUI_IMAGE_FRAME {
    LARGE_INTEGER liTimeStamp;
    DWORD dwFrameNumber;
    NUI_IMAGE_TYPE eImageType;
    NUI_IMAGE_RESOLUTION eResolution;
    INuiFrameTexture *pFrameTexture;
    DWORD dwFrameFlags;
    NUI_IMAGE_VIEW_AREA ViewArea;
} NUI_IMAGE_FRAME;

typedef struct INuiFrameTextureVtbl {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(INuiFrameTexture *This, REFIID riid, void **ppvObject);
    ULONG (STDMETHODCALLTYPE *AddRef)(INuiFrameTexture *This);
    ULONG (STDMETHODCALLTYPE *Release)(INuiFrameTexture *This);
    int (STDMETHODCALLTYPE *BufferLen)(INuiFrameTexture *This);
    int (STDMETHODCALLTYPE *Pitch)(INuiFrameTexture *This);
    HRESULT (STDMETHODCALLTYPE *LockRect)(INuiFrameTexture *This, UINT Level, NUI_LOCKED_RECT *pLockedRect, RECT *pRect, DWORD Flags);
    HRESULT (STDMETHODCALLTYPE *GetLevelDesc)(INuiFrameTexture *This, UINT Level, NUI_SURFACE_DESC *pDesc);
    HRESULT (STDMETHODCALLTYPE *UnlockRect)(INuiFrameTexture *This, UINT Level);
} INuiFrameTextureVtbl;

struct INuiFrameTexture {
    const INuiFrameTextureVtbl *lpVtbl;
};

typedef struct INuiSensorVtbl {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(INuiSensor *This, REFIID riid, void **ppvObject);
    ULONG (STDMETHODCALLTYPE *AddRef)(INuiSensor *This);
    ULONG (STDMETHODCALLTYPE *Release)(INuiSensor *This);
    HRESULT (STDMETHODCALLTYPE *NuiInitialize)(INuiSensor *This, DWORD dwFlags);
    void (STDMETHODCALLTYPE *NuiShutdown)(INuiSensor *This);
    HRESULT (STDMETHODCALLTYPE *NuiSetFrameEndEvent)(INuiSensor *This, HANDLE hEvent, DWORD dwFrameEventFlag);
    HRESULT (STDMETHODCALLTYPE *NuiImageStreamOpen)(INuiSensor *This, NUI_IMAGE_TYPE eImageType, NUI_IMAGE_RESOLUTION eResolution, DWORD dwImageFrameFlags, DWORD dwFrameLimit, HANDLE hNextFrameEvent, HANDLE *phStreamHandle);
    HRESULT (STDMETHODCALLTYPE *NuiImageStreamSetImageFrameFlags)(INuiSensor *This, HANDLE hStream, DWORD dwImageFrameFlags);
    HRESULT (STDMETHODCALLTYPE *NuiImageStreamGetImageFrameFlags)(INuiSensor *This, HANDLE hStream, DWORD *pdwImageFrameFlags);
    HRESULT (STDMETHODCALLTYPE *NuiImageStreamGetNextFrame)(INuiSensor *This, HANDLE hStream, DWORD dwMillisecondsToWait, NUI_IMAGE_FRAME *pImageFrame);
    HRESULT (STDMETHODCALLTYPE *NuiImageStreamReleaseFrame)(INuiSensor *This, HANDLE hStream, NUI_IMAGE_FRAME *pImageFrame);
    HRESULT (STDMETHODCALLTYPE *NuiImageGetColorPixelCoordinatesFromDepthPixel)(INuiSensor *This, NUI_IMAGE_RESOLUTION eColorResolution, const NUI_IMAGE_VIEW_AREA *pcViewArea, LONG lDepthX, LONG lDepthY, USHORT usDepthValue, LONG *plColorX, LONG *plColorY);
    HRESULT (STDMETHODCALLTYPE *NuiImageGetColorPixelCoordinatesFromDepthPixelAtResolution)(INuiSensor *This, NUI_IMAGE_RESOLUTION eColorResolution, NUI_IMAGE_RESOLUTION eDepthResolution, const NUI_IMAGE_VIEW_AREA *pcViewArea, LONG lDepthX, LONG lDepthY, USHORT usDepthValue, LONG *plColorX, LONG *plColorY);
    HRESULT (STDMETHODCALLTYPE *NuiImageGetColorPixelCoordinateFrameFromDepthPixelFrameAtResolution)(INuiSensor *This, NUI_IMAGE_RESOLUTION eColorResolution, NUI_IMAGE_RESOLUTION eDepthResolution, DWORD cDepthValues, USHORT *pDepthValues, DWORD cColorCoordinates, LONG *pColorCoordinates);
    HRESULT (STDMETHODCALLTYPE *NuiCameraElevationSetAngle)(INuiSensor *This, LONG lAngleDegrees);
    HRESULT (STDMETHODCALLTYPE *NuiCameraElevationGetAngle)(INuiSensor *This, LONG *plAngleDegrees);
    HRESULT (STDMETHODCALLTYPE *NuiSkeletonTrackingEnable)(INuiSensor *This, HANDLE hNextFrameEvent, DWORD dwFlags);
    HRESULT (STDMETHODCALLTYPE *NuiSkeletonTrackingDisable)(INuiSensor *This);
    HRESULT (STDMETHODCALLTYPE *NuiSkeletonSetTrackedSkeletons)(INuiSensor *This, DWORD *TrackingIDs);
    HRESULT (STDMETHODCALLTYPE *NuiSkeletonGetNextFrame)(INuiSensor *This, DWORD dwMillisecondsToWait, void *pSkeletonFrame);
    HRESULT (STDMETHODCALLTYPE *NuiTransformSmooth)(INuiSensor *This, void *pSkeletonFrame, const void *pSmoothingParams);
    HRESULT (STDMETHODCALLTYPE *NuiGetAudioSource)(INuiSensor *This, void **ppDmo);
    int (STDMETHODCALLTYPE *NuiInstanceIndex)(INuiSensor *This);
    BSTR (STDMETHODCALLTYPE *NuiDeviceConnectionId)(INuiSensor *This);
    BSTR (STDMETHODCALLTYPE *NuiUniqueId)(INuiSensor *This);
    BSTR (STDMETHODCALLTYPE *NuiAudioArrayId)(INuiSensor *This);
    HRESULT (STDMETHODCALLTYPE *NuiStatus)(INuiSensor *This);
    DWORD (STDMETHODCALLTYPE *NuiInitializationFlags)(INuiSensor *This);
    HRESULT (STDMETHODCALLTYPE *NuiGetCoordinateMapper)(INuiSensor *This, void **pMapping);
    HRESULT (STDMETHODCALLTYPE *NuiImageFrameGetDepthImagePixelFrameTexture)(INuiSensor *This, HANDLE hStream, NUI_IMAGE_FRAME *pImageFrame, BOOL *pNearMode, INuiFrameTexture **ppFrameTexture);
} INuiSensorVtbl;

struct INuiSensor {
    const INuiSensorVtbl *lpVtbl;
};

#include <poppack.h>

typedef HRESULT (WINAPI *pfn_NuiGetSensorCount)(int *pCount);
typedef HRESULT (WINAPI *pfn_NuiCreateSensorByIndex)(int index, INuiSensor **ppNuiSensor);

static HMODULE h_kinect10 = NULL;
static pfn_NuiGetSensorCount fn_NuiGetSensorCount = NULL;
static pfn_NuiCreateSensorByIndex fn_NuiCreateSensorByIndex = NULL;
static INuiSensor *nui_sensor = NULL;
static HANDLE nui_color_stream = NULL;
static HANDLE nui_depth_stream = NULL;
static HANDLE nui_color_event = NULL;
static HANDLE nui_depth_event = NULL;

static int ensure_kinect10_loaded(void) {
    if (h_kinect10 && fn_NuiGetSensorCount && fn_NuiCreateSensorByIndex) {
        return 1;
    }
    h_kinect10 = LoadLibraryA("Kinect10.dll");
    if (!h_kinect10) {
        return 0;
    }
    fn_NuiGetSensorCount = (pfn_NuiGetSensorCount)(void *)GetProcAddress(h_kinect10, "NuiGetSensorCount");
    fn_NuiCreateSensorByIndex = (pfn_NuiCreateSensorByIndex)(void *)GetProcAddress(h_kinect10, "NuiCreateSensorByIndex");
    if (!fn_NuiGetSensorCount || !fn_NuiCreateSensorByIndex) {
        FreeLibrary(h_kinect10);
        h_kinect10 = NULL;
        return 0;
    }
    return 1;
}

/* ---------- 2. OpenKinect libfreenect (freenect.dll) runtime ABI fallback ---------- */

typedef struct _freenect_context freenect_context;
typedef struct _freenect_device freenect_device;

typedef enum {
    FREENECT_LOG_WARNING = 2
} freenect_loglevel;

typedef enum {
    FREENECT_DEVICE_MOTOR = 0x01,
    FREENECT_DEVICE_CAMERA = 0x02
} freenect_device_flags;

typedef enum {
    FREENECT_RESOLUTION_MEDIUM = 1
} freenect_resolution;

typedef enum {
    FREENECT_VIDEO_RGB = 0
} freenect_video_format;

typedef enum {
    FREENECT_DEPTH_MM = 5
} freenect_depth_format;

typedef enum {
    FREENECT_LED_OFF = 0
} freenect_led_options;

typedef struct {
    uint32_t reserved;
    int32_t resolution;
    int32_t format;
    int32_t bytes;
    int16_t width;
    int16_t height;
    int8_t data_bits_per_pixel;
    int8_t padding_bits_per_pixel;
    int8_t framerate;
    int8_t is_valid;
} freenect_frame_mode;

typedef void (*freenect_depth_cb)(freenect_device *dev, void *depth, uint32_t timestamp);
typedef void (*freenect_video_cb)(freenect_device *dev, void *video, uint32_t timestamp);

typedef int (*pfn_freenect_init)(freenect_context **ctx, void *usb_ctx);
typedef int (*pfn_freenect_shutdown)(freenect_context *ctx);
typedef void (*pfn_freenect_set_log_level)(freenect_context *ctx, freenect_loglevel level);
typedef int (*pfn_freenect_process_events)(freenect_context *ctx);
typedef int (*pfn_freenect_num_devices)(freenect_context *ctx);
typedef void (*pfn_freenect_select_subdevices)(freenect_context *ctx, freenect_device_flags subdevs);
typedef int (*pfn_freenect_open_device)(freenect_context *ctx, freenect_device **dev, int index);
typedef int (*pfn_freenect_close_device)(freenect_device *dev);
typedef freenect_frame_mode (*pfn_freenect_find_video_mode)(freenect_resolution res, freenect_video_format fmt);
typedef freenect_frame_mode (*pfn_freenect_find_depth_mode)(freenect_resolution res, freenect_depth_format fmt);
typedef int (*pfn_freenect_set_video_mode)(freenect_device *dev, freenect_frame_mode mode);
typedef int (*pfn_freenect_set_depth_mode)(freenect_device *dev, freenect_frame_mode mode);
typedef void (*pfn_freenect_set_video_callback)(freenect_device *dev, freenect_video_cb cb);
typedef void (*pfn_freenect_set_depth_callback)(freenect_device *dev, freenect_depth_cb cb);
typedef int (*pfn_freenect_start_video)(freenect_device *dev);
typedef int (*pfn_freenect_start_depth)(freenect_device *dev);
typedef int (*pfn_freenect_stop_video)(freenect_device *dev);
typedef int (*pfn_freenect_stop_depth)(freenect_device *dev);
typedef int (*pfn_freenect_set_tilt_degs)(freenect_device *dev, double angle);
typedef int (*pfn_freenect_set_led)(freenect_device *dev, freenect_led_options option);

static HMODULE h_freenect = NULL;
static pfn_freenect_init fn_init = NULL;
static pfn_freenect_shutdown fn_shutdown = NULL;
static pfn_freenect_set_log_level fn_set_log_level = NULL;
static pfn_freenect_process_events fn_process_events = NULL;
static pfn_freenect_num_devices fn_num_devices = NULL;
static pfn_freenect_select_subdevices fn_select_subdevices = NULL;
static pfn_freenect_open_device fn_open_device = NULL;
static pfn_freenect_close_device fn_close_device = NULL;
static pfn_freenect_find_video_mode fn_find_video_mode = NULL;
static pfn_freenect_find_depth_mode fn_find_depth_mode = NULL;
static pfn_freenect_set_video_mode fn_set_video_mode = NULL;
static pfn_freenect_set_depth_mode fn_set_depth_mode = NULL;
static pfn_freenect_set_video_callback fn_set_video_callback = NULL;
static pfn_freenect_set_depth_callback fn_set_depth_callback = NULL;
static pfn_freenect_start_video fn_start_video = NULL;
static pfn_freenect_start_depth fn_start_depth = NULL;
static pfn_freenect_stop_video fn_stop_video = NULL;
static pfn_freenect_stop_depth fn_stop_depth = NULL;
static pfn_freenect_set_tilt_degs fn_set_tilt_degs = NULL;
static pfn_freenect_set_led fn_set_led = NULL;

static int ensure_freenect_loaded(void) {
    if (h_freenect && fn_init && fn_open_device && fn_num_devices) {
        return 1;
    }

    char selfPath[MAX_PATH];
    HMODULE selfMod = NULL;
    if (GetModuleHandleExA(
            GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            (LPCSTR)&ensure_freenect_loaded,
            &selfMod) && GetModuleFileNameA(selfMod, selfPath, MAX_PATH) > 0) {
        char *slash = strrchr(selfPath, '\\');
        if (!slash) {
            slash = strrchr(selfPath, '/');
        }
        if (slash) {
            *slash = '\0';
            char dllPath[MAX_PATH + 32];
            snprintf(dllPath, sizeof(dllPath), "%s\\freenect.dll", selfPath);
            h_freenect = LoadLibraryExA(dllPath, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
            if (!h_freenect) {
                snprintf(dllPath, sizeof(dllPath), "%s\\libfreenect.dll", selfPath);
                h_freenect = LoadLibraryExA(dllPath, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
            }
        }
    }

    if (!h_freenect) {
        h_freenect = LoadLibraryA("freenect.dll");
    }
    if (!h_freenect) {
        h_freenect = LoadLibraryA("libfreenect.dll");
    }
    if (!h_freenect) {
        return 0;
    }

    fn_init = (pfn_freenect_init)(void *)GetProcAddress(h_freenect, "freenect_init");
    fn_shutdown = (pfn_freenect_shutdown)(void *)GetProcAddress(h_freenect, "freenect_shutdown");
    fn_set_log_level = (pfn_freenect_set_log_level)(void *)GetProcAddress(h_freenect, "freenect_set_log_level");
    fn_process_events = (pfn_freenect_process_events)(void *)GetProcAddress(h_freenect, "freenect_process_events");
    fn_num_devices = (pfn_freenect_num_devices)(void *)GetProcAddress(h_freenect, "freenect_num_devices");
    fn_select_subdevices = (pfn_freenect_select_subdevices)(void *)GetProcAddress(h_freenect, "freenect_select_subdevices");
    fn_open_device = (pfn_freenect_open_device)(void *)GetProcAddress(h_freenect, "freenect_open_device");
    fn_close_device = (pfn_freenect_close_device)(void *)GetProcAddress(h_freenect, "freenect_close_device");
    fn_find_video_mode = (pfn_freenect_find_video_mode)(void *)GetProcAddress(h_freenect, "freenect_find_video_mode");
    fn_find_depth_mode = (pfn_freenect_find_depth_mode)(void *)GetProcAddress(h_freenect, "freenect_find_depth_mode");
    fn_set_video_mode = (pfn_freenect_set_video_mode)(void *)GetProcAddress(h_freenect, "freenect_set_video_mode");
    fn_set_depth_mode = (pfn_freenect_set_depth_mode)(void *)GetProcAddress(h_freenect, "freenect_set_depth_mode");
    fn_set_video_callback = (pfn_freenect_set_video_callback)(void *)GetProcAddress(h_freenect, "freenect_set_video_callback");
    fn_set_depth_callback = (pfn_freenect_set_depth_callback)(void *)GetProcAddress(h_freenect, "freenect_set_depth_callback");
    fn_start_video = (pfn_freenect_start_video)(void *)GetProcAddress(h_freenect, "freenect_start_video");
    fn_start_depth = (pfn_freenect_start_depth)(void *)GetProcAddress(h_freenect, "freenect_start_depth");
    fn_stop_video = (pfn_freenect_stop_video)(void *)GetProcAddress(h_freenect, "freenect_stop_video");
    fn_stop_depth = (pfn_freenect_stop_depth)(void *)GetProcAddress(h_freenect, "freenect_stop_depth");
    fn_set_tilt_degs = (pfn_freenect_set_tilt_degs)(void *)GetProcAddress(h_freenect, "freenect_set_tilt_degs");
    fn_set_led = (pfn_freenect_set_led)(void *)GetProcAddress(h_freenect, "freenect_set_led");

    if (!fn_init || !fn_shutdown || !fn_process_events || !fn_num_devices
        || !fn_select_subdevices || !fn_open_device || !fn_close_device
        || !fn_find_video_mode || !fn_find_depth_mode || !fn_set_video_mode
        || !fn_set_depth_mode || !fn_set_video_callback || !fn_set_depth_callback
        || !fn_start_video || !fn_start_depth || !fn_stop_video || !fn_stop_depth) {
        FreeLibrary(h_freenect);
        h_freenect = NULL;
        return 0;
    }
    return 1;
}

#else

#include <libfreenect.h>
#include <pthread.h>
typedef pthread_mutex_t kmutex_t;
typedef pthread_t kthread_t;
#define KMUTEX_INIT(m) pthread_mutex_init(&(m), NULL)
#define KMUTEX_LOCK(m) pthread_mutex_lock(&(m))
#define KMUTEX_UNLOCK(m) pthread_mutex_unlock(&(m))
#define KMUTEX_DESTROY(m) pthread_mutex_destroy(&(m))

static int ensure_kinect10_loaded(void) { return 0; }
static int ensure_freenect_loaded(void) { return 1; }
#define fn_init freenect_init
#define fn_shutdown freenect_shutdown
#define fn_set_log_level freenect_set_log_level
#define fn_process_events freenect_process_events
#define fn_num_devices freenect_num_devices
#define fn_select_subdevices freenect_select_subdevices
#define fn_open_device freenect_open_device
#define fn_close_device freenect_close_device
#define fn_find_video_mode freenect_find_video_mode
#define fn_find_depth_mode freenect_find_depth_mode
#define fn_set_video_mode freenect_set_video_mode
#define fn_set_depth_mode freenect_set_depth_mode
#define fn_set_video_callback freenect_set_video_callback
#define fn_set_depth_callback freenect_set_depth_callback
#define fn_start_video freenect_start_video
#define fn_start_depth freenect_start_depth
#define fn_stop_video freenect_stop_video
#define fn_stop_depth freenect_stop_depth
#define fn_set_tilt_degs freenect_set_tilt_degs
#define fn_set_led freenect_set_led

#endif

#define BACKEND_NONE 0
#define BACKEND_KINECT10 1
#define BACKEND_FREENECT 2

static int active_backend = BACKEND_NONE;
static freenect_context *f_ctx = NULL;
static freenect_device *f_dev = NULL;
static volatile int device_initialized = 0;
static volatile int pump_running = 0;
static volatile int rgb_ready = 0;
static volatile int depth_ready = 0;

static uint8_t *rgb_buffer = NULL;
static uint16_t *depth_buffer = NULL;
static kmutex_t frame_mutex;
static kthread_t pump_thread;

static void rgb_callback(freenect_device *dev, void *rgb, uint32_t timestamp) {
    (void)dev;
    (void)timestamp;
    if (!rgb || !rgb_buffer) {
        return;
    }
    KMUTEX_LOCK(frame_mutex);
    memcpy(rgb_buffer, rgb, RGB_BYTES);
    rgb_ready = 1;
    KMUTEX_UNLOCK(frame_mutex);
}

static void depth_callback(freenect_device *dev, void *depth, uint32_t timestamp) {
    (void)dev;
    (void)timestamp;
    if (!depth || !depth_buffer) {
        return;
    }
    KMUTEX_LOCK(frame_mutex);
    memcpy(depth_buffer, depth, DEPTH_PIXELS * sizeof(uint16_t));
    depth_ready = 1;
    KMUTEX_UNLOCK(frame_mutex);
}

#ifdef _WIN32

static void pump_kinect10_color(void) {
    NUI_IMAGE_FRAME frame;
    if (FAILED(nui_sensor->lpVtbl->NuiImageStreamGetNextFrame(nui_sensor, nui_color_stream, 0, &frame))) {
        return;
    }
    INuiFrameTexture *tex = frame.pFrameTexture;
    if (tex) {
        NUI_LOCKED_RECT rect;
        if (SUCCEEDED(tex->lpVtbl->LockRect(tex, 0, &rect, NULL, 0)) && rect.Pitch > 0 && rect.pBits) {
            KMUTEX_LOCK(frame_mutex);
            for (int y = 0; y < KINECT_H; y++) {
                const uint8_t *src = rect.pBits + y * rect.Pitch;
                uint8_t *dst = rgb_buffer + y * KINECT_W * 3;
                for (int x = 0; x < KINECT_W; x++) {
                    dst[0] = src[2]; /* R from BGRX */
                    dst[1] = src[1]; /* G */
                    dst[2] = src[0]; /* B */
                    src += 4;
                    dst += 3;
                }
            }
            rgb_ready = 1;
            KMUTEX_UNLOCK(frame_mutex);
            tex->lpVtbl->UnlockRect(tex, 0);
        }
    }
    nui_sensor->lpVtbl->NuiImageStreamReleaseFrame(nui_sensor, nui_color_stream, &frame);
}

static void pump_kinect10_depth(void) {
    NUI_IMAGE_FRAME frame;
    if (FAILED(nui_sensor->lpVtbl->NuiImageStreamGetNextFrame(nui_sensor, nui_depth_stream, 0, &frame))) {
        return;
    }

    BOOL nearMode = FALSE;
    INuiFrameTexture *depthTex = NULL;
    int usedExtended = 0;

    if (nui_sensor->lpVtbl->NuiImageFrameGetDepthImagePixelFrameTexture &&
        SUCCEEDED(nui_sensor->lpVtbl->NuiImageFrameGetDepthImagePixelFrameTexture(nui_sensor, nui_depth_stream, &frame, &nearMode, &depthTex)) &&
        depthTex) {
        NUI_LOCKED_RECT rect;
        if (SUCCEEDED(depthTex->lpVtbl->LockRect(depthTex, 0, &rect, NULL, 0)) && rect.Pitch > 0 && rect.pBits) {
            KMUTEX_LOCK(frame_mutex);
            for (int y = 0; y < KINECT_H; y++) {
                const NUI_DEPTH_IMAGE_PIXEL *src = (const NUI_DEPTH_IMAGE_PIXEL *)(rect.pBits + y * rect.Pitch);
                uint16_t *dst = depth_buffer + y * KINECT_W;
                for (int x = 0; x < KINECT_W; x++) {
                    dst[x] = src[x].depth;
                }
            }
            depth_ready = 1;
            KMUTEX_UNLOCK(frame_mutex);
            depthTex->lpVtbl->UnlockRect(depthTex, 0);
            usedExtended = 1;
        }
        depthTex->lpVtbl->Release(depthTex);
    }

    if (!usedExtended && frame.pFrameTexture) {
        INuiFrameTexture *tex = frame.pFrameTexture;
        NUI_LOCKED_RECT rect;
        if (SUCCEEDED(tex->lpVtbl->LockRect(tex, 0, &rect, NULL, 0)) && rect.Pitch > 0 && rect.pBits) {
            KMUTEX_LOCK(frame_mutex);
            for (int y = 0; y < KINECT_H; y++) {
                const uint16_t *src = (const uint16_t *)(rect.pBits + y * rect.Pitch);
                uint16_t *dst = depth_buffer + y * KINECT_W;
                for (int x = 0; x < KINECT_W; x++) {
                    dst[x] = (uint16_t)(src[x] >> NUI_IMAGE_PLAYER_INDEX_SHIFT);
                }
            }
            depth_ready = 1;
            KMUTEX_UNLOCK(frame_mutex);
            tex->lpVtbl->UnlockRect(tex, 0);
        }
    }

    nui_sensor->lpVtbl->NuiImageStreamReleaseFrame(nui_sensor, nui_depth_stream, &frame);
}

static DWORD WINAPI kinect10_event_pump(LPVOID arg) {
    (void)arg;
    HANDLE events[2] = { nui_color_event, nui_depth_event };
    while (pump_running && nui_sensor) {
        WaitForMultipleObjects(2, events, FALSE, 30);
        if (!pump_running) {
            break;
        }
        pump_kinect10_color();
        pump_kinect10_depth();
    }
    return 0;
}

static DWORD WINAPI freenect_event_pump(LPVOID arg) {
    (void)arg;
    while (pump_running && f_ctx && fn_process_events) {
        fn_process_events(f_ctx);
    }
    return 0;
}

static int init_kinect10(void) {
    if (!ensure_kinect10_loaded()) {
        return 0;
    }

    int count = 0;
    if (FAILED(fn_NuiGetSensorCount(&count)) || count < 1) {
        return 0;
    }

    INuiSensor *candidate = NULL;
    for (int i = 0; i < count; i++) {
        INuiSensor *s = NULL;
        if (SUCCEEDED(fn_NuiCreateSensorByIndex(i, &s)) && s) {
            HRESULT st = s->lpVtbl->NuiStatus(s);
            if (st == S_OK || st == S_NUI_INITIALIZING) {
                candidate = s;
                break;
            }
            s->lpVtbl->Release(s);
        }
    }
    if (!candidate) {
        return 0;
    }

    HRESULT hr = candidate->lpVtbl->NuiInitialize(candidate, NUI_INITIALIZE_FLAG_USES_COLOR | NUI_INITIALIZE_FLAG_USES_DEPTH);
    if (FAILED(hr)) {
        candidate->lpVtbl->Release(candidate);
        return 0;
    }

    nui_color_event = CreateEventA(NULL, TRUE, FALSE, NULL);
    nui_depth_event = CreateEventA(NULL, TRUE, FALSE, NULL);

    hr = candidate->lpVtbl->NuiImageStreamOpen(
        candidate,
        NUI_IMAGE_TYPE_COLOR,
        NUI_IMAGE_RESOLUTION_640x480,
        0,
        2,
        nui_color_event,
        &nui_color_stream
    );
    if (FAILED(hr)) {
        candidate->lpVtbl->NuiShutdown(candidate);
        candidate->lpVtbl->Release(candidate);
        if (nui_color_event) { CloseHandle(nui_color_event); nui_color_event = NULL; }
        if (nui_depth_event) { CloseHandle(nui_depth_event); nui_depth_event = NULL; }
        return 0;
    }

    hr = candidate->lpVtbl->NuiImageStreamOpen(
        candidate,
        NUI_IMAGE_TYPE_DEPTH,
        NUI_IMAGE_RESOLUTION_640x480,
        0,
        2,
        nui_depth_event,
        &nui_depth_stream
    );
    if (FAILED(hr)) {
        candidate->lpVtbl->NuiShutdown(candidate);
        candidate->lpVtbl->Release(candidate);
        if (nui_color_event) { CloseHandle(nui_color_event); nui_color_event = NULL; }
        if (nui_depth_event) { CloseHandle(nui_depth_event); nui_depth_event = NULL; }
        return 0;
    }

    nui_sensor = candidate;
    return 1;
}

#else

static int init_kinect10(void) { return 0; }

static void *freenect_event_pump(void *arg) {
    (void)arg;
    while (pump_running && f_ctx) {
        fn_process_events(f_ctx);
    }
    return NULL;
}

#endif

static int init_freenect(void) {
    if (!ensure_freenect_loaded()) {
        return 0;
    }
    if (fn_init(&f_ctx, NULL) < 0) {
        return 0;
    }
    if (fn_set_log_level) {
        fn_set_log_level(f_ctx, FREENECT_LOG_WARNING);
    }
    fn_select_subdevices(f_ctx, (freenect_device_flags)(FREENECT_DEVICE_CAMERA | FREENECT_DEVICE_MOTOR));

    if (fn_num_devices(f_ctx) < 1) {
        fn_shutdown(f_ctx);
        f_ctx = NULL;
        return 0;
    }
    if (fn_open_device(f_ctx, &f_dev, 0) < 0) {
        fn_shutdown(f_ctx);
        f_ctx = NULL;
        return 0;
    }

    fn_set_video_mode(f_dev, fn_find_video_mode(FREENECT_RESOLUTION_MEDIUM, FREENECT_VIDEO_RGB));
    fn_set_depth_mode(f_dev, fn_find_depth_mode(FREENECT_RESOLUTION_MEDIUM, FREENECT_DEPTH_MM));
    fn_set_video_callback(f_dev, rgb_callback);
    fn_set_depth_callback(f_dev, depth_callback);

    if (fn_start_video(f_dev) < 0 || fn_start_depth(f_dev) < 0) {
        fn_stop_video(f_dev);
        fn_stop_depth(f_dev);
        fn_close_device(f_dev);
        fn_shutdown(f_ctx);
        f_dev = NULL;
        f_ctx = NULL;
        return 0;
    }
    return 1;
}

JNIEXPORT jboolean JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_initNative
  (JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    if (device_initialized) {
        return JNI_TRUE;
    }

    rgb_buffer = (uint8_t *)calloc(RGB_BYTES, 1);
    depth_buffer = (uint16_t *)calloc(DEPTH_PIXELS, sizeof(uint16_t));
    if (!rgb_buffer || !depth_buffer) {
        free(rgb_buffer);
        free(depth_buffer);
        rgb_buffer = NULL;
        depth_buffer = NULL;
        return JNI_FALSE;
    }

    KMUTEX_INIT(frame_mutex);
    rgb_ready = 0;
    depth_ready = 0;

    if (init_kinect10()) {
        active_backend = BACKEND_KINECT10;
        pump_running = 1;
#ifdef _WIN32
        pump_thread = CreateThread(NULL, 0, kinect10_event_pump, NULL, 0, NULL);
#endif
        device_initialized = 1;
        return JNI_TRUE;
    }

    if (init_freenect()) {
        active_backend = BACKEND_FREENECT;
        pump_running = 1;
#ifdef _WIN32
        pump_thread = CreateThread(NULL, 0, freenect_event_pump, NULL, 0, NULL);
#else
        pthread_create(&pump_thread, NULL, freenect_event_pump, NULL);
#endif
        device_initialized = 1;
        return JNI_TRUE;
    }

    KMUTEX_DESTROY(frame_mutex);
    free(rgb_buffer);
    free(depth_buffer);
    rgb_buffer = NULL;
    depth_buffer = NULL;
    active_backend = BACKEND_NONE;
    return JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_shutdownNative
  (JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    if (!device_initialized) {
        return;
    }

    pump_running = 0;
#ifdef _WIN32
    if (nui_color_event) { SetEvent(nui_color_event); }
    if (nui_depth_event) { SetEvent(nui_depth_event); }
    if (pump_thread) {
        WaitForSingleObject(pump_thread, 2500);
        CloseHandle(pump_thread);
        pump_thread = NULL;
    }
    if (active_backend == BACKEND_KINECT10 && nui_sensor) {
        nui_sensor->lpVtbl->NuiShutdown(nui_sensor);
        nui_sensor->lpVtbl->Release(nui_sensor);
        nui_sensor = NULL;
        nui_color_stream = NULL;
        nui_depth_stream = NULL;
    }
    if (nui_color_event) { CloseHandle(nui_color_event); nui_color_event = NULL; }
    if (nui_depth_event) { CloseHandle(nui_depth_event); nui_depth_event = NULL; }
#else
    pthread_join(pump_thread, NULL);
#endif

    if (active_backend == BACKEND_FREENECT) {
        if (f_dev) {
            fn_stop_depth(f_dev);
            fn_stop_video(f_dev);
            fn_close_device(f_dev);
            f_dev = NULL;
        }
        if (f_ctx) {
            fn_shutdown(f_ctx);
            f_ctx = NULL;
        }
    }

    KMUTEX_DESTROY(frame_mutex);
    free(rgb_buffer);
    free(depth_buffer);
    rgb_buffer = NULL;
    depth_buffer = NULL;
    active_backend = BACKEND_NONE;
    device_initialized = 0;
}

JNIEXPORT jboolean JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_grabFramesNative
  (JNIEnv *env, jclass cls, jbyteArray rgbArray, jshortArray depthArray) {
    (void)cls;
    if (!device_initialized || !rgb_buffer || !depth_buffer) {
        return JNI_FALSE;
    }

    KMUTEX_LOCK(frame_mutex);
    int hasNew = rgb_ready;
    if (hasNew) {
        if (rgbArray && (*env)->GetArrayLength(env, rgbArray) >= RGB_BYTES) {
            (*env)->SetByteArrayRegion(env, rgbArray, 0, RGB_BYTES, (jbyte *)rgb_buffer);
        }
        if (depthArray && (*env)->GetArrayLength(env, depthArray) >= DEPTH_PIXELS) {
            (*env)->SetShortArrayRegion(env, depthArray, 0, DEPTH_PIXELS, (jshort *)depth_buffer);
        }
        rgb_ready = 0;
        depth_ready = 0;
    }
    KMUTEX_UNLOCK(frame_mutex);

    return hasNew ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_setTiltNative
  (JNIEnv *env, jclass cls, jdouble angle) {
    (void)env;
    (void)cls;
    if (!device_initialized) {
        return;
    }
#ifdef _WIN32
    if (active_backend == BACKEND_KINECT10 && nui_sensor) {
        LONG deg = (LONG)(angle >= 0.0 ? (angle + 0.5) : (angle - 0.5));
        if (deg < -27) deg = -27;
        if (deg > 27) deg = 27;
        nui_sensor->lpVtbl->NuiCameraElevationSetAngle(nui_sensor, deg);
        return;
    }
#endif
    if (active_backend == BACKEND_FREENECT && f_dev && fn_set_tilt_degs) {
        fn_set_tilt_degs(f_dev, (double)angle);
    }
}

JNIEXPORT void JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_setLedNative
  (JNIEnv *env, jclass cls, jint mode) {
    (void)env;
    (void)cls;
    if (device_initialized && active_backend == BACKEND_FREENECT && f_dev && fn_set_led) {
        fn_set_led(f_dev, (freenect_led_options)mode);
    }
}

/* Returns: 0 = ready (Kinect10 or libfreenect), 1 = runtime loaded but 0 ready cameras, 2 = neither Kinect10 nor freenect.dll found */
JNIEXPORT jint JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_getBackendStatusNative
  (JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    if (device_initialized && active_backend != BACKEND_NONE) {
        return 0;
    }

    int anyRuntime = 0;
#ifdef _WIN32
    if (ensure_kinect10_loaded()) {
        anyRuntime = 1;
        int count = 0;
        if (SUCCEEDED(fn_NuiGetSensorCount(&count)) && count > 0) {
            for (int i = 0; i < count; i++) {
                INuiSensor *s = NULL;
                if (SUCCEEDED(fn_NuiCreateSensorByIndex(i, &s)) && s) {
                    HRESULT st = s->lpVtbl->NuiStatus(s);
                    s->lpVtbl->Release(s);
                    if (st == S_OK || st == S_NUI_INITIALIZING) {
                        return 0;
                    }
                }
            }
        }
    }
#endif

    if (ensure_freenect_loaded()) {
        anyRuntime = 1;
        freenect_context *ctx = NULL;
        if (fn_init(&ctx, NULL) >= 0) {
            fn_select_subdevices(ctx, FREENECT_DEVICE_CAMERA);
            int num_devices = fn_num_devices(ctx);
            fn_shutdown(ctx);
            if (num_devices > 0) {
                return 0;
            }
        }
    }

    return anyRuntime ? 1 : 2;
}

JNIEXPORT jboolean JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_checkKinectNative
  (JNIEnv *env, jclass cls) {
    return Java_com_bbsmocap_client_devices_KinectMocapDevice_getBackendStatusNative(env, cls) == 0
        ? JNI_TRUE
        : JNI_FALSE;
}
