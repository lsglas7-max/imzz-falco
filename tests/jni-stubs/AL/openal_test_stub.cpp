#include <AL/al.h>
#include <AL/alc.h>

struct ALCdevice { int marker; };
struct ALCcontext { int marker; };

namespace {
ALCdevice gDevice{1};
ALCcontext gContext{1};
}

extern "C" ALCdevice *alcOpenDevice(const ALCchar *) {
    return &gDevice;
}

extern "C" ALCcontext *alcCreateContext(ALCdevice *device, const ALCint *) {
    return device == nullptr ? nullptr : &gContext;
}

extern "C" ALCboolean alcMakeContextCurrent(ALCcontext *) {
    return ALC_TRUE;
}

extern "C" void alcDestroyContext(ALCcontext *) {}

extern "C" ALCboolean alcCloseDevice(ALCdevice *) {
    return ALC_TRUE;
}

extern "C" const ALCchar *alcGetString(ALCdevice *, ALCenum) {
    return "AXIS host-test audio device";
}

extern "C" const ALchar *alGetString(ALenum) {
    return "AXIS host-test OpenAL";
}
