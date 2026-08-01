#include <jni.h>
#include <libfreenect.h>
#include <stdlib.h>
#include <string.h>

static freenect_context *f_ctx = NULL;
static freenect_device *f_dev = NULL;
static int device_initialized = 0;
static int rgb_ready = 0;
static uint8_t *rgb_buffer = NULL;
static int rgb_width = 640;
static int rgb_height = 480;

static void rgb_callback(freenect_device *dev, void *rgb, uint32_t timestamp) {
    if (rgb_buffer && rgb) {
        memcpy(rgb_buffer, rgb, rgb_width * rgb_height * 3);
        rgb_ready = 1;
    }
}

JNIEXPORT jboolean JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_initNative
  (JNIEnv *env, jclass cls) {
    if (device_initialized) {
        return JNI_TRUE;
    }

    if (freenect_init(&f_ctx, NULL) < 0) {
        return JNI_FALSE;
    }

    freenect_set_log_level(f_ctx, FREENECT_LOG_WARNING);
    freenect_select_subdevices(f_ctx, FREENECT_DEVICE_CAMERA);

    int num_devices = freenect_num_devices(f_ctx);
    if (num_devices < 1) {
        freenect_shutdown(f_ctx);
        f_ctx = NULL;
        return JNI_FALSE;
    }

    if (freenect_open_device(f_ctx, &f_dev, 0) < 0) {
        freenect_shutdown(f_ctx);
        f_ctx = NULL;
        return JNI_FALSE;
    }

    rgb_buffer = (uint8_t*)malloc(rgb_width * rgb_height * 3);
    if (!rgb_buffer) {
        freenect_close_device(f_dev);
        freenect_shutdown(f_ctx);
        f_dev = NULL;
        f_ctx = NULL;
        return JNI_FALSE;
    }

    freenect_set_video_mode(f_dev, freenect_find_video_mode(FREENECT_RESOLUTION_MEDIUM, FREENECT_VIDEO_RGB));
    freenect_set_video_callback(f_dev, rgb_callback);

    if (freenect_start_video(f_dev) < 0) {
        free(rgb_buffer);
        rgb_buffer = NULL;
        freenect_close_device(f_dev);
        freenect_shutdown(f_ctx);
        f_dev = NULL;
        f_ctx = NULL;
        return JNI_FALSE;
    }

    device_initialized = 1;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_shutdownNative
  (JNIEnv *env, jclass cls) {
    if (!device_initialized) {
        return;
    }

    if (f_dev) {
        freenect_stop_video(f_dev);
        freenect_close_device(f_dev);
        f_dev = NULL;
    }

    if (rgb_buffer) {
        free(rgb_buffer);
        rgb_buffer = NULL;
    }

    if (f_ctx) {
        freenect_shutdown(f_ctx);
        f_ctx = NULL;
    }

    device_initialized = 0;
}

JNIEXPORT jboolean JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_grabFrameNative
  (JNIEnv *env, jclass cls, jbyteArray rgbArray) {
    if (!device_initialized || !f_ctx || !f_dev || !rgb_buffer) {
        return JNI_FALSE;
    }

    rgb_ready = 0;
    
    int timeout = 100;
    while (timeout > 0 && !rgb_ready) {
        freenect_process_events(f_ctx);
        timeout--;
    }

    if (!rgb_ready) {
        return JNI_FALSE;
    }

    if (rgbArray) {
        jsize len = (*env)->GetArrayLength(env, rgbArray);
        if (len >= rgb_width * rgb_height * 3) {
            (*env)->SetByteArrayRegion(env, rgbArray, 0, rgb_width * rgb_height * 3, (jbyte*)rgb_buffer);
        }
    }

    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_setTiltNative
  (JNIEnv *env, jclass cls, jdouble angle) {
    if (!device_initialized || !f_dev) {
        return;
    }
    freenect_set_tilt_degs(f_dev, (double)angle);
}

JNIEXPORT void JNICALL Java_com_bbsmocap_client_devices_KinectMocapDevice_setLedNative
  (JNIEnv *env, jclass cls, jint mode) {
    if (!device_initialized || !f_dev) {
        return;
    }
    freenect_set_led(f_dev, (freenect_led_options)mode);
}

JNIEXPORT jboolean JNICALL Java_com_bbsmocap_client_devices_KinectScanner_checkKinectNative
  (JNIEnv *env, jclass cls) {
    freenect_context *ctx = NULL;
    
    if (freenect_init(&ctx, NULL) < 0) {
        return JNI_FALSE;
    }

    int num_devices = freenect_num_devices(ctx);
    freenect_shutdown(ctx);

    return (num_devices > 0) ? JNI_TRUE : JNI_FALSE;
}
