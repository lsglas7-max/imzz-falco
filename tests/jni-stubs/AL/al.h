#ifndef AXIS_TEST_OPENAL_AL_H
#define AXIS_TEST_OPENAL_AL_H

typedef char ALchar;
typedef int ALenum;

#define AL_VERSION 0xB002

#ifdef __cplusplus
extern "C" {
#endif
const ALchar *alGetString(ALenum parameter);
#ifdef __cplusplus
}
#endif

#endif
