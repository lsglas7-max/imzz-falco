#include "axis_input_router.hpp"

#include <cassert>
#include <cstdint>
#include <cstring>
#include <iostream>

int main() {
    AxisInputRouter router;
    AxisInputEvent event{};

    assert(!router.enqueue("keyDown", "W", 0, 0, 0.0F, 1));
    assert(!router.enqueue("unsupported", "W", 0, 0, 0.0F, 1));
    assert(!router.enqueue("keyDown", "", 0, 0, 0.0F, 1));
    assert(!router.enqueue("keyDown", std::string(256, 'W').c_str(), 0, 0, 0.0F, 1));
    assert(!router.poll(&event));
    assert(router.attach("axis-test-session"));
    assert(router.isAttached());

    assert(router.enqueue("keyDown", "W", 0, 0, 1.0F, 4));
    assert(router.enqueue("mouseMove", "", 18, -7, 0.0F, 4));
    assert(router.enqueue("mouseDown", "LEFT", 0, 0, 1.0F, 4));
    assert(router.pending() == 3U);

    assert(router.poll(&event));
    assert(std::strcmp(event.type, "keyDown") == 0);
    assert(std::strcmp(event.code, "W") == 0);
    assert(event.pointerId == 4);
    const uint64_t firstSequence = event.sequence;

    assert(router.poll(&event));
    assert(std::strcmp(event.type, "mouseMove") == 0);
    assert(event.x == 18 && event.y == -7);
    assert(event.sequence > firstSequence);
    assert(router.poll(&event));
    assert(std::strcmp(event.type, "mouseDown") == 0);
    assert(std::strcmp(event.code, "LEFT") == 0);

    assert(router.releaseAll() == 2U);
    assert(router.pending() == 2U);
    assert(router.poll(&event));
    assert(std::strcmp(event.type, "keyUp") == 0);
    assert(std::strcmp(event.code, "W") == 0);
    assert(router.poll(&event));
    assert(std::strcmp(event.type, "mouseUp") == 0);
    assert(std::strcmp(event.code, "LEFT") == 0);
    assert(!router.poll(&event));

    // Two pointers holding the same virtual key must not release it until
    // the last pointer sends keyUp.
    assert(router.enqueue("keyDown", "W", 0, 0, 1.0F, 11));
    assert(router.enqueue("keyDown", "W", 0, 0, 1.0F, 12));
    assert(router.poll(&event));
    assert(router.poll(&event));
    assert(router.enqueue("keyUp", "W", 0, 0, 0.0F, 11));
    assert(router.poll(&event));
    assert(router.releaseAll() == 1U);
    assert(router.poll(&event));
    assert(std::strcmp(event.type, "keyUp") == 0);
    assert(std::strcmp(event.code, "W") == 0);

    // New window, Unicode, and multi-touch records preserve the fixed IPC struct.
    assert(router.enqueue("charInput", "", 0x1F642, 0, 0.0F, 0));
    assert(router.enqueue("cursorEnter", "", 0, 0, 1.0F, 0));
    assert(router.enqueue("windowFocus", "", 0, 0, 1.0F, 0));
    assert(router.enqueue("windowSize", "", 1280, 720, 0.0F, 0));
    assert(router.enqueue("touchDown", "", 440, 250, 1.0F, 21));
    assert(router.enqueue("touchMove", "", 470, 260, 0.0F, 21));
    assert(router.poll(&event) && std::strcmp(event.type, "charInput") == 0 && event.x == 0x1F642);
    assert(router.poll(&event) && std::strcmp(event.type, "cursorEnter") == 0);
    assert(router.poll(&event) && std::strcmp(event.type, "windowFocus") == 0);
    assert(router.poll(&event) && std::strcmp(event.type, "windowSize") == 0 && event.x == 1280 && event.y == 720);
    assert(router.poll(&event) && std::strcmp(event.type, "touchDown") == 0 && event.pointerId == 21);
    assert(router.poll(&event) && std::strcmp(event.type, "touchMove") == 0 && event.x == 470);
    assert(router.releaseAll() == 1U);
    assert(router.poll(&event) && std::strcmp(event.type, "touchUp") == 0 && event.pointerId == 21);

    for (std::size_t index = 0; index < AxisInputRouter::kCapacity; ++index) {
        assert(router.enqueue("mouseMove", "", static_cast<int32_t>(index), 0, 0.0F, 1));
    }
    assert(!router.enqueue("mouseMove", "", 0, 0, 0.0F, 1));
    assert(router.pending() == AxisInputRouter::kCapacity);

    router.detach();
    assert(!router.isAttached());
    assert(router.pending() == 0U);
    assert(!router.enqueue("keyDown", "A", 0, 0, 0.0F, 2));

    std::cout << "AXIS native input router tests passed\n";
    return 0;
}
