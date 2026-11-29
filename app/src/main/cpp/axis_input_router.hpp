#ifndef IMZYY_AXIS_INPUT_ROUTER_HPP
#define IMZYY_AXIS_INPUT_ROUTER_HPP

#include <chrono>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <condition_variable>
#include <deque>
#include <mutex>
#include <map>
#include <set>
#include <string>

struct AxisInputEvent {
    char type[16]{};
    char code[256]{};
    int32_t x = 0;
    int32_t y = 0;
    int32_t pointerId = 0;
    float value = 0.0F;
    uint64_t sequence = 0;
    int64_t timestampNs = 0;
};

class AxisInputRouter final {
public:
    static constexpr std::size_t kCapacity = 512;

    bool attach(const std::string& sessionId) {
        if (sessionId.empty()) return false;
        std::lock_guard<std::mutex> lock(mutex_);
        queue_.clear();
        pressedKeys_.clear();
        pressedMouseButtons_.clear();
        pressedTouchPointers_.clear();
        sessionId_ = sessionId;
        attached_ = true;
        condition_.notify_all();
        return true;
    }

    void detach() {
        std::lock_guard<std::mutex> lock(mutex_);
        attached_ = false;
        sessionId_.clear();
        queue_.clear();
        pressedKeys_.clear();
        pressedMouseButtons_.clear();
        pressedTouchPointers_.clear();
        condition_.notify_all();
    }

    bool isAttached() const {
        std::lock_guard<std::mutex> lock(mutex_);
        return attached_;
    }

    std::size_t pending() const {
        std::lock_guard<std::mutex> lock(mutex_);
        return queue_.size();
    }

    bool enqueue(const char* type, const char* code, int32_t x, int32_t y,
                 float value, int32_t pointerId) {
        if (type == nullptr || code == nullptr || !isAllowedType(type)) return false;
        if (std::strlen(type) >= sizeof(AxisInputEvent::type)
                || std::strlen(code) >= sizeof(AxisInputEvent::code)) return false;
        if ((std::strcmp(type, "keyDown") == 0 || std::strcmp(type, "keyUp") == 0
                || std::strcmp(type, "mouseDown") == 0 || std::strcmp(type, "mouseUp") == 0
                || std::strcmp(type, "command") == 0) && code[0] == '\0') return false;
        if ((std::strcmp(type, "touchDown") == 0 || std::strcmp(type, "touchMove") == 0
                || std::strcmp(type, "touchUp") == 0) && pointerId < 0) return false;
        if (std::strcmp(type, "charInput") == 0 && (x < 0 || x > 0x10FFFF
                || (x >= 0xD800 && x <= 0xDFFF))) return false;
        if (std::strcmp(type, "windowSize") == 0 && (x < 1 || y < 1)) return false;
        std::lock_guard<std::mutex> lock(mutex_);
        if (!attached_ || queue_.size() >= kCapacity) return false;

        AxisInputEvent event{};
        copyText(event.type, sizeof(event.type), type);
        copyText(event.code, sizeof(event.code), code);
        event.x = x;
        event.y = y;
        event.value = value;
        event.pointerId = pointerId;
        event.sequence = nextSequence_++;
        event.timestampNs = nowNs();
        queue_.push_back(event);
        condition_.notify_one();
        return true;
    }

    bool poll(AxisInputEvent* output) {
        if (output == nullptr) return false;
        std::lock_guard<std::mutex> lock(mutex_);
        if (!attached_ || queue_.empty()) return false;
        *output = queue_.front();
        queue_.pop_front();
        updatePressedState(*output);
        return true;
    }

    bool waitPoll(AxisInputEvent* output, uint32_t timeoutMs) {
        if (output == nullptr) return false;
        std::unique_lock<std::mutex> lock(mutex_);
        condition_.wait_for(lock, std::chrono::milliseconds(timeoutMs), [this] {
            return !attached_ || !queue_.empty();
        });
        if (!attached_ || queue_.empty()) return false;
        *output = queue_.front();
        queue_.pop_front();
        updatePressedState(*output);
        return true;
    }

    std::size_t releaseAll() {
        std::lock_guard<std::mutex> lock(mutex_);
        if (!attached_) return 0;

        // Clearing pending input before enqueueing releases guarantees that a
        // key-up is not blocked behind a full queue when the game loses focus.
        queue_.clear();
        std::size_t released = 0;
        for (const auto& entry : pressedKeys_) {
            if (!entry.second.empty() && appendRelease("keyUp", entry.first)) ++released;
        }
        for (const auto& entry : pressedMouseButtons_) {
            if (!entry.second.empty() && appendRelease("mouseUp", entry.first)) ++released;
        }
        for (const int32_t pointerId : pressedTouchPointers_) {
            if (appendTouchRelease(pointerId)) ++released;
        }
        pressedKeys_.clear();
        pressedMouseButtons_.clear();
        pressedTouchPointers_.clear();
        condition_.notify_all();
        return released;
    }

private:
    static void copyText(char* destination, std::size_t capacity, const char* source) {
        if (capacity == 0) return;
        std::strncpy(destination, source, capacity - 1);
        destination[capacity - 1] = '\0';
    }

    static bool isAllowedType(const char* type) {
        return std::strcmp(type, "keyDown") == 0 || std::strcmp(type, "keyUp") == 0
                || std::strcmp(type, "mouseDown") == 0 || std::strcmp(type, "mouseUp") == 0
                || std::strcmp(type, "mouseMove") == 0 || std::strcmp(type, "mouseScroll") == 0
                || std::strcmp(type, "command") == 0 || std::strcmp(type, "charInput") == 0
                || std::strcmp(type, "cursorEnter") == 0 || std::strcmp(type, "windowFocus") == 0
                || std::strcmp(type, "windowSize") == 0 || std::strcmp(type, "touchDown") == 0
                || std::strcmp(type, "touchMove") == 0 || std::strcmp(type, "touchUp") == 0;
    }

    static int64_t nowNs() {
        return std::chrono::duration_cast<std::chrono::nanoseconds>(
                std::chrono::steady_clock::now().time_since_epoch()).count();
    }

    void updatePressedState(const AxisInputEvent& event) {
        const std::string code(event.code);
        if (std::strcmp(event.type, "keyDown") == 0) pressedKeys_[code].insert(event.pointerId);
        else if (std::strcmp(event.type, "keyUp") == 0) erasePointer(pressedKeys_, code, event.pointerId);
        else if (std::strcmp(event.type, "mouseDown") == 0) pressedMouseButtons_[code].insert(event.pointerId);
        else if (std::strcmp(event.type, "mouseUp") == 0) erasePointer(pressedMouseButtons_, code, event.pointerId);
        else if (std::strcmp(event.type, "touchDown") == 0) pressedTouchPointers_.insert(event.pointerId);
        else if (std::strcmp(event.type, "touchUp") == 0) pressedTouchPointers_.erase(event.pointerId);
    }

    static void erasePointer(std::map<std::string, std::set<int32_t>>& pressed,
                             const std::string& code, int32_t pointerId) {
        const auto found = pressed.find(code);
        if (found == pressed.end()) return;
        found->second.erase(pointerId);
        if (found->second.empty()) pressed.erase(found);
    }

    bool appendTouchRelease(int32_t pointerId) {
        if (queue_.size() >= kCapacity) return false;
        AxisInputEvent event{};
        copyText(event.type, sizeof(event.type), "touchUp");
        event.pointerId = pointerId;
        event.sequence = nextSequence_++;
        event.timestampNs = nowNs();
        queue_.push_back(event);
        return true;
    }

    bool appendRelease(const char* type, const std::string& code) {
        if (queue_.size() >= kCapacity) return false;
        AxisInputEvent event{};
        copyText(event.type, sizeof(event.type), type);
        copyText(event.code, sizeof(event.code), code.c_str());
        event.sequence = nextSequence_++;
        event.timestampNs = nowNs();
        queue_.push_back(event);
        return true;
    }

    mutable std::mutex mutex_;
    std::condition_variable condition_;
    std::deque<AxisInputEvent> queue_;
    std::map<std::string, std::set<int32_t>> pressedKeys_;
    std::map<std::string, std::set<int32_t>> pressedMouseButtons_;
    std::set<int32_t> pressedTouchPointers_;
    std::string sessionId_;
    bool attached_ = false;
    uint64_t nextSequence_ = 1;
};

#endif  // IMZYY_AXIS_INPUT_ROUTER_HPP
