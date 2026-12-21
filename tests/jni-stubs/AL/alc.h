#ifndef AXIS_TEST_OPENAL_ALC_H
#define AXIS_TEST_OPENAL_ALC_H

typedef char ALCchar;
typedef int ALCenum;
typedef int ALCboolean;
typedef int ALCint;
typedef struct ALCdevice ALCdevice;
typedef struct ALCcontext ALCcontext;

#define ALC_FALSE 0
#define ALC_TRUE 1
#define ALC_DEVICE_SPECIFIER 0x1005

#ifdef __cplusplus
extern "C" {
#endif
ALCdevice *alcOpenDevice(const ALCchar *deviceName);
ALCcontext *alcCreateContext(ALCdevice *device, const ALCint *attributes);
ALCboolean alcMakeContextCurrent(ALCcontext *context);
void alcDestroyContext(ALCcontext *context);
ALCboolean alcCloseDevice(ALCdevice *device);
const ALCchar *alcGetString(ALCdevice *device, ALCenum parameter);
#ifdef __cplusplus
}
#endif

#endif
