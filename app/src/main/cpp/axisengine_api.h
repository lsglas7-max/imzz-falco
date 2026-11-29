#ifndef IMZYY_AXISENGINE_API_H
#define IMZYY_AXISENGINE_API_H

#include "axis_input_router.hpp"

#if defined(__GNUC__)
#define AXIS_EXPORT __attribute__((visibility("default")))
#else
#define AXIS_EXPORT
#endif

// Runtime contract for the AXIS Minecraft host. The game host attaches only
// after its JVM, LWJGL window and input backend are ready, then polls this queue
// on the game/window thread and converts each event to its LWJGL event model.
extern "C" AXIS_EXPORT bool axisengine_set_game_host_attached(bool attached, const char* session_id);
extern "C" AXIS_EXPORT bool axisengine_poll_game_input(AxisInputEvent* event);
extern "C" AXIS_EXPORT std::size_t axisengine_pending_game_input();
extern "C" AXIS_EXPORT std::size_t axisengine_release_all_game_input();
extern "C" AXIS_EXPORT bool axisengine_wait_game_input(AxisInputEvent* event, uint32_t timeout_ms);
// Distinguish a queue attached by the launcher from a child-JVM client that
// has actually connected to the Unix-socket input bridge.
extern "C" AXIS_EXPORT bool axisengine_input_ipc_is_listening();
extern "C" AXIS_EXPORT bool axisengine_input_ipc_is_connected();

#endif  // IMZYY_AXISENGINE_API_H
