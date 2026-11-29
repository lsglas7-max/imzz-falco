#ifndef AXIS_RENDERER_PLUGIN_H
#define AXIS_RENDERER_PLUGIN_H

#include <EGL/egl.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define AXIS_RENDERER_PLUGIN_ABI_V1 1u
#define AXIS_RENDERER_PLUGIN_ENTRY "axis_renderer_get_api_v1"

/* Plugin callbacks execute on the EGL owner thread while the supplied context is current. */
typedef struct AxisRendererPluginV1 {
    uint32_t abi_version;
    uint32_t struct_size;
    const char* renderer_id;
    const char* display_name;
    int (*initialize)(EGLDisplay display, EGLSurface surface, EGLContext context, int width, int height);
    int (*resize)(int width, int height);
    int (*render_frame)(int64_t frame_time_nanos);
    void (*shutdown)(void);
} AxisRendererPluginV1;

typedef const AxisRendererPluginV1* (*AxisRendererGetApiV1)(void);

#ifdef __cplusplus
}
#endif
#endif
