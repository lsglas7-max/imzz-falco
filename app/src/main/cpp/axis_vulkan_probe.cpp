#include <jni.h>
#include <vulkan/vulkan.h>

#include <algorithm>
#include <cstring>
#include <set>
#include <sstream>
#include <string>
#include <vector>

namespace {

std::string jsonEscape(const char* value) {
    std::string output;
    if (value == nullptr) return output;
    for (const unsigned char character : std::string(value)) {
        switch (character) {
            case '\\': output += "\\\\"; break;
            case '"': output += "\\\""; break;
            case '\n': output += "\\n"; break;
            case '\r': output += "\\r"; break;
            case '\t': output += "\\t"; break;
            default: if (character >= 0x20) output += static_cast<char>(character); break;
        }
    }
    return output;
}

std::set<std::string> enumerateExtensions(VkPhysicalDevice device) {
    uint32_t count = 0;
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, nullptr) != VK_SUCCESS || count == 0) return {};
    std::vector<VkExtensionProperties> properties(count);
    if (vkEnumerateDeviceExtensionProperties(device, nullptr, &count, properties.data()) != VK_SUCCESS) return {};
    std::set<std::string> result;
    for (const VkExtensionProperties& property : properties) result.emplace(property.extensionName);
    return result;
}

std::string probeVulkan() {
    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "IMZYY AXIS";
    appInfo.applicationVersion = VK_MAKE_VERSION(1, 22, 0);
    appInfo.pEngineName = "AXIS";
    appInfo.engineVersion = VK_MAKE_VERSION(1, 22, 0);
    appInfo.apiVersion = VK_API_VERSION_1_0;

    VkInstanceCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &appInfo;
    VkInstance instance = VK_NULL_HANDLE;
    VkResult created = vkCreateInstance(&createInfo, nullptr, &instance);
    if (created != VK_SUCCESS || instance == VK_NULL_HANDLE) {
        return std::string("{\"available\":false,\"zinkPreliminaryCandidate\":false,\"zinkPrerequisitesVerified\":false,\"fullProfileVerified\":false,\"error\":\"")
                + "vkCreateInstance_failed_" + std::to_string(static_cast<int>(created)) + "\"}";
    }

    uint32_t physicalCount = 0;
    VkResult enumerated = vkEnumeratePhysicalDevices(instance, &physicalCount, nullptr);
    if (enumerated != VK_SUCCESS || physicalCount == 0) {
        vkDestroyInstance(instance, nullptr);
        return "{\"available\":false,\"zinkPreliminaryCandidate\":false,\"zinkPrerequisitesVerified\":false,\"fullProfileVerified\":false,\"error\":\"no_vulkan_physical_device\"}";
    }
    std::vector<VkPhysicalDevice> physicalDevices(physicalCount);
    enumerated = vkEnumeratePhysicalDevices(instance, &physicalCount, physicalDevices.data());
    if (enumerated != VK_SUCCESS || physicalCount == 0) {
        vkDestroyInstance(instance, nullptr);
        return "{\"available\":false,\"zinkPreliminaryCandidate\":false,\"zinkPrerequisitesVerified\":false,\"fullProfileVerified\":false,\"error\":\"physical_device_enumeration_failed\"}";
    }

    std::ostringstream json;
    json << "{\"available\":true,\"physicalDeviceCount\":" << physicalCount << ",\"devices\":[";
    bool anyZinkBasic = false;
    bool first = true;
    for (VkPhysicalDevice device : physicalDevices) {
        VkPhysicalDeviceProperties properties{};
        VkPhysicalDeviceFeatures features{};
        vkGetPhysicalDeviceProperties(device, &properties);
        vkGetPhysicalDeviceFeatures(device, &features);
        const std::set<std::string> extensions = enumerateExtensions(device);
        const char* requiredExtensions[] = {
            "VK_KHR_maintenance1",
            "VK_KHR_maintenance5",
            "VK_KHR_create_renderpass2",
            "VK_KHR_imageless_framebuffer",
            "VK_KHR_timeline_semaphore",
            "VK_KHR_dynamic_rendering",
            "VK_KHR_external_memory"
        };
        std::vector<std::string> missing;
        for (const char* required : requiredExtensions) {
            if (extensions.find(required) == extensions.end()) missing.emplace_back(required);
        }
        if (features.logicOp != VK_TRUE) missing.emplace_back("feature:logicOp");
        if (features.fillModeNonSolid != VK_TRUE) missing.emplace_back("feature:fillModeNonSolid");
        if (features.alphaToOne != VK_TRUE) missing.emplace_back("feature:alphaToOne");
        if (features.shaderClipDistance != VK_TRUE) missing.emplace_back("feature:shaderClipDistance");
        if (features.independentBlend != VK_TRUE) missing.emplace_back("feature:independentBlend");
        const bool basic = missing.empty();
        anyZinkBasic = anyZinkBasic || basic;

        if (!first) json << ',';
        first = false;
        json << "{\"name\":\"" << jsonEscape(properties.deviceName) << "\",\"apiVersion\":"
             << VK_VERSION_MAJOR(properties.apiVersion) << '.' << VK_VERSION_MINOR(properties.apiVersion)
             << ",\"vendorId\":" << properties.vendorID << ",\"deviceId\":" << properties.deviceID
             << ",\"zinkBasicRequirements\":" << (basic ? "true" : "false") << ",\"missing\":[";
        for (size_t index = 0; index < missing.size(); ++index) {
            if (index != 0) json << ',';
            json << '"' << jsonEscape(missing[index].c_str()) << '"';
        }
        json << "]}";
    }
    json << "],\"zinkPreliminaryCandidate\":" << (anyZinkBasic ? "true" : "false")
         << ",\"zinkPrerequisitesVerified\":false"
         << ",\"fullProfileVerified\":false"
         << ",\"note\":\"This is only a preliminary hardware probe. The complete Mesa Zink Vulkan profile, Mesa runtime packaging and Minecraft EGL/GLFW path are not validated.\"}";
    vkDestroyInstance(instance, nullptr);
    return json.str();
}
}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_imzyyaxis_launcher_AxisNativeEngine_nativeProbeVulkan(JNIEnv* env, jclass) {
    return env->NewStringUTF(probeVulkan().c_str());
}
