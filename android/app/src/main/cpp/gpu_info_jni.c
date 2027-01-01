/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2025 Electronic Arts Inc.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
**
**      This program is distributed in the hope that it will be useful,
**      but WITHOUT ANY WARRANTY; without even the implied warranty of
**      MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**      GNU General Public License for more details.
**
**      You should have received a copy of the GNU General Public License
**      along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/


/*
 * Vulkan physical-device query for the launcher's System Requirements screen.
 *
 * Android's SDK has no Java Vulkan binding, so the only way a launcher can read
 * VkPhysicalDeviceProperties is through the loader itself.  This file is that call, and nothing
 * else: it creates an instance, enumerates the physical devices, reports each one's properties,
 * extensions and the three features the engine requires, and destroys everything before returning.
 * It never creates a logical device, a queue or a swapchain, so it cannot disturb the game's later
 * use of the driver, and it touches no game code.
 *
 * It is a separate library (libgpuinfo.so) rather than part of libgenerals.so on purpose: loading
 * the engine to ask a question would run the engine's static initialisers in the launcher process.
 *
 * The answer is a String[] in a small text protocol, so the parsing stays plain Java and
 * unit-tested on the host:
 *
 *   element 0          the probe's own outcome - "probe=2", "status=...", and on failure the
 *                      VkResult that ended it, so "no Vulkan device" is never confused with
 *                      "the loader could not be asked"
 *   element 1..n       one report per physical device, as "key=value" lines
 *
 * status=devices     the enumeration ran; deviceCount devices follow
 * status=no-device   the enumeration ran and the loader lists no physical device
 * status=create-instance-failed / enumerate-failed / out-of-memory
 *                    the probe could not answer; vkResult/vkResultName say why
 *
 * Only the first two cases describe the device.  The rest mean the question was not answered,
 * which the launcher reports as "could not be verified", never as "no Vulkan".
 */

/* clock_gettime is POSIX 2008.  A strict -std=c11 build (the host check this file gets on a machine
 * with no NDK) hides it without the feature-test macro; bionic declares it either way. */
#ifndef _POSIX_C_SOURCE
#define _POSIX_C_SOURCE 200809L
#endif

#include <jni.h>
#include <stdarg.h>
#include <time.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <vulkan/vulkan.h>

#define FEATURE_COUNT 3
/* A device list or an extension list can change between the size query and the fetch; the spec
 * answers that with VK_INCOMPLETE, and a bounded retry turns it into an answer instead of a
 * spurious failure. */
#define DEVICE_ENUM_ATTEMPTS 4
#define EXTENSION_ENUM_ATTEMPTS 3

/* One device's report, built as text.  4 KB is far more than the properties and three extensions
 * need; anything a driver overflows is truncated rather than overrunning the buffer. */
typedef struct {
    char *text;
    size_t capacity;
    size_t length;
} Report;

static void report_init(Report *report, char *buffer, size_t capacity) {
    report->text = buffer;
    report->capacity = capacity;
    report->length = 0;
    if (capacity > 0) {
        buffer[0] = '\0';
    }
}

static void report_append(Report *report, const char *format, ...) {
    if (report->text == NULL || report->length + 1 >= report->capacity) {
        return;
    }
    va_list args;
    va_start(args, format);
    int written = vsnprintf(report->text + report->length, report->capacity - report->length,
            format, args);
    va_end(args);
    if (written > 0) {
        report->length += (size_t) written;
        if (report->length >= report->capacity) {
            report->length = report->capacity - 1;
        }
    }
}

/* The symbolic name of a VkResult, for the header's diagnostic line.  Only the codes the probe can
 * actually meet are named; anything else is reported numerically and never guessed. */
static const char *vk_result_name(VkResult result) {
    switch (result) {
        case VK_SUCCESS: return "VK_SUCCESS";
        case VK_NOT_READY: return "VK_NOT_READY";
        case VK_TIMEOUT: return "VK_TIMEOUT";
        case VK_INCOMPLETE: return "VK_INCOMPLETE";
        case VK_ERROR_OUT_OF_HOST_MEMORY: return "VK_ERROR_OUT_OF_HOST_MEMORY";
        case VK_ERROR_OUT_OF_DEVICE_MEMORY: return "VK_ERROR_OUT_OF_DEVICE_MEMORY";
        case VK_ERROR_INITIALIZATION_FAILED: return "VK_ERROR_INITIALIZATION_FAILED";
        case VK_ERROR_DEVICE_LOST: return "VK_ERROR_DEVICE_LOST";
        case VK_ERROR_MEMORY_MAP_FAILED: return "VK_ERROR_MEMORY_MAP_FAILED";
        case VK_ERROR_LAYER_NOT_PRESENT: return "VK_ERROR_LAYER_NOT_PRESENT";
        case VK_ERROR_EXTENSION_NOT_PRESENT: return "VK_ERROR_EXTENSION_NOT_PRESENT";
        case VK_ERROR_FEATURE_NOT_PRESENT: return "VK_ERROR_FEATURE_NOT_PRESENT";
        case VK_ERROR_INCOMPATIBLE_DRIVER: return "VK_ERROR_INCOMPATIBLE_DRIVER";
        case VK_ERROR_TOO_MANY_OBJECTS: return "VK_ERROR_TOO_MANY_OBJECTS";
        case VK_ERROR_FORMAT_NOT_SUPPORTED: return "VK_ERROR_FORMAT_NOT_SUPPORTED";
        case VK_ERROR_FRAGMENTED_POOL: return "VK_ERROR_FRAGMENTED_POOL";
        case VK_ERROR_UNKNOWN: return "VK_ERROR_UNKNOWN";
        default: return NULL;
    }
}

/* Whether the loader offers an instance-level extension.  Optional by design: a loader without it
 * still enumerates devices, the driver name is just missing. */
static int has_instance_extension(const char *wanted) {
    uint32_t capacity = 16;
    for (int attempt = 0; attempt < EXTENSION_ENUM_ATTEMPTS; attempt++) {
        uint32_t count = capacity;
        VkExtensionProperties *properties = calloc(count, sizeof(VkExtensionProperties));
        if (properties == NULL) {
            return 0;
        }
        VkResult result = vkEnumerateInstanceExtensionProperties(NULL, &count, properties);
        int found = 0;
        if (result == VK_SUCCESS || result == VK_INCOMPLETE) {
            for (uint32_t i = 0; i < count && i < capacity; i++) {
                if (strcmp(properties[i].extensionName, wanted) == 0) {
                    found = 1;
                    break;
                }
            }
        }
        free(properties);
        if (found) {
            return 1;
        }
        if (result != VK_INCOMPLETE) {
            return 0;
        }
        capacity *= 2;
    }
    return 0;
}

/* Whether a physical device reports an extension.  A driver may return VK_INCOMPLETE when its list
 * grew between the size query and the fetch; the entries written are valid, so they are searched
 * and the fetch is retried with a larger array before giving up. */
static int has_device_extension(VkPhysicalDevice device, const char *wanted) {
    uint32_t capacity = 64;
    for (int attempt = 0; attempt < EXTENSION_ENUM_ATTEMPTS; attempt++) {
        uint32_t count = capacity;
        VkExtensionProperties *properties = calloc(count, sizeof(VkExtensionProperties));
        if (properties == NULL) {
            return 0;
        }
        VkResult result = vkEnumerateDeviceExtensionProperties(device, NULL, &count, properties);
        int found = 0;
        if (result == VK_SUCCESS || result == VK_INCOMPLETE) {
            for (uint32_t i = 0; i < count && i < capacity; i++) {
                if (strcmp(properties[i].extensionName, wanted) == 0) {
                    found = 1;
                    break;
                }
            }
        }
        free(properties);
        if (found) {
            return 1;
        }
        if (result != VK_INCOMPLETE) {
            return 0;
        }
        capacity *= 2;
    }
    return 0;
}

/* VK_KHR_driver_properties is optional.  Reached through the loader rather than a link-time symbol,
 * because a 1.0 instance only has the KHR spelling and a 1.1+ instance has both.  A driver that
 * ignores the chain leaves the fields empty, and nothing is reported for them. */
static void append_driver_properties(Report *report, VkInstance instance, VkPhysicalDevice device,
        const VkPhysicalDeviceProperties *properties) {
    PFN_vkGetPhysicalDeviceProperties2 getProperties2 = NULL;
    if (properties->apiVersion >= VK_API_VERSION_1_1) {
        getProperties2 = (PFN_vkGetPhysicalDeviceProperties2) vkGetInstanceProcAddr(
                instance, "vkGetPhysicalDeviceProperties2");
    }
    if (getProperties2 == NULL) {
        getProperties2 = (PFN_vkGetPhysicalDeviceProperties2) vkGetInstanceProcAddr(
                instance, "vkGetPhysicalDeviceProperties2KHR");
    }
    if (getProperties2 == NULL) {
        return;
    }
    VkPhysicalDeviceDriverPropertiesKHR driver;
    memset(&driver, 0, sizeof(driver));
    driver.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES_KHR;
    VkPhysicalDeviceProperties2 properties2;
    memset(&properties2, 0, sizeof(properties2));
    properties2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
    properties2.pNext = &driver;
    getProperties2(device, &properties2);
    if (driver.driverName[0] != '\0') {
        report_append(report, "driverName=%s\n", driver.driverName);
    }
    if (driver.driverInfo[0] != '\0') {
        report_append(report, "driverInfo=%s\n", driver.driverInfo);
    }
}

/* One physical device, as the driver describes it.  The extensions and features listed are the ones
 * AndroidRequirements names - the renderer's own requirements, not this file's opinion - and each is
 * reported present or absent so the Java side can say which one is missing. */
static void append_device(Report *report, VkInstance instance, VkPhysicalDevice device) {
    VkPhysicalDeviceProperties properties;
    memset(&properties, 0, sizeof(properties));
    vkGetPhysicalDeviceProperties(device, &properties);

    report_append(report, "name=%s\n", properties.deviceName);
    report_append(report, "vendor=0x%x\n", properties.vendorID);
    report_append(report, "device=0x%x\n", properties.deviceID);
    report_append(report, "type=%d\n", (int) properties.deviceType);
    report_append(report, "api=%d\n", (int) properties.apiVersion);
    report_append(report, "driver=%d\n", (int) properties.driverVersion);
    append_driver_properties(report, instance, device, &properties);

    static const char *required_extensions[] = {
        "VK_KHR_swapchain",
        "VK_KHR_maintenance1",
        NULL,
    };
    for (int i = 0; required_extensions[i] != NULL; i++) {
        int present = has_device_extension(device, required_extensions[i]);
        report_append(report, "ext=%s:%d\n", required_extensions[i], present ? 1 : 0);
    }

    VkPhysicalDeviceFeatures features;
    memset(&features, 0, sizeof(features));
    vkGetPhysicalDeviceFeatures(device, &features);
    static const char *feature_names[FEATURE_COUNT] = {
        "independentBlend", "imageCubeArray", "sampleRateShading",
    };
    const VkBool32 feature_values[FEATURE_COUNT] = {
        features.independentBlend,
        features.imageCubeArray,
        features.sampleRateShading,
    };
    for (int i = 0; i < FEATURE_COUNT; i++) {
        report_append(report, "feature=%s:%d\n", feature_names[i],
                feature_values[i] != VK_FALSE ? 1 : 0);
    }
}

/* Enumerates the physical devices, retrying when the count changes under it (VK_INCOMPLETE).
 * On success *devices_out is either NULL (zero devices) or an array the caller must free. */
static VkResult enumerate_physical_devices(VkInstance instance, uint32_t *count_out,
        VkPhysicalDevice **devices_out) {
    *count_out = 0;
    *devices_out = NULL;
    for (int attempt = 0; attempt < DEVICE_ENUM_ATTEMPTS; attempt++) {
        uint32_t count = 0;
        VkResult result = vkEnumeratePhysicalDevices(instance, &count, NULL);
        if (result != VK_SUCCESS) {
            return result;
        }
        if (count == 0) {
            return VK_SUCCESS;
        }
        VkPhysicalDevice *devices = calloc(count, sizeof(VkPhysicalDevice));
        if (devices == NULL) {
            return VK_ERROR_OUT_OF_HOST_MEMORY;
        }
        result = vkEnumeratePhysicalDevices(instance, &count, devices);
        if (result == VK_SUCCESS) {
            *count_out = count;
            *devices_out = devices;
            return VK_SUCCESS;
        }
        free(devices);
        if (result != VK_INCOMPLETE) {
            return result;
        }
    }
    return VK_INCOMPLETE;
}

/* The array the Java side reads: element 0 is the header, then one element per device. */
static jobjectArray build_result(JNIEnv *env, const char *header, VkInstance instance,
        uint32_t count, VkPhysicalDevice *devices) {
    jclass stringClass = (*env)->FindClass(env, "java/lang/String");
    if (stringClass == NULL) {
        return NULL;
    }
    jsize length = (jsize) count + 1;
    jobjectArray result = (*env)->NewObjectArray(env, length, stringClass, NULL);
    if (result == NULL) {
        return NULL;
    }
    jstring headerText = (*env)->NewStringUTF(env, header);
    if (headerText == NULL) {
        return NULL;
    }
    (*env)->SetObjectArrayElement(env, result, 0, headerText);
    (*env)->DeleteLocalRef(env, headerText);
    if ((*env)->ExceptionCheck(env)) {
        return NULL;
    }

    char buffer[4096];
    for (uint32_t i = 0; i < count; i++) {
        Report report;
        report_init(&report, buffer, sizeof(buffer));
        append_device(&report, instance, devices[i]);
        jstring text = (*env)->NewStringUTF(env, buffer);
        if (text == NULL) {
            return NULL;
        }
        (*env)->SetObjectArrayElement(env, result, (jsize) (i + 1), text);
        (*env)->DeleteLocalRef(env, text);
        if ((*env)->ExceptionCheck(env)) {
            return NULL;
        }
    }
    return result;
}

/* A header-only answer, for the paths that could not reach a device list. */
static jobjectArray build_failure(JNIEnv *env, const char *status, VkResult result,
        uint32_t instanceApi) {
    char header[256];
    Report report;
    report_init(&report, header, sizeof(header));
    report_append(&report, "probe=2\nstatus=%s\n", status);
    report_append(&report, "vkResult=%d\n", (int) result);
    const char *name = vk_result_name(result);
    if (name != NULL) {
        report_append(&report, "vkResultName=%s\n", name);
    }
    report_append(&report, "deviceCount=0\ninstanceApi=%d\n", (int) instanceApi);
    return build_result(env, header, VK_NULL_HANDLE, 0, NULL);
}

JNIEXPORT jobjectArray JNICALL
Java_com_ports_zerohourreforged_NativeVulkanProbe_nativeEnumerate(JNIEnv *env, jclass clazz) {
    (void) clazz;

    /* Ask the loader for no more than it has: a 1.1 instance is what exposes the driver's own name,
     * but asking a 1.0 loader for one fails with VK_ERROR_INCOMPATIBLE_DRIVER, which would look like
     * a driver fault instead of a loader limit. */
    uint32_t instanceApi = VK_API_VERSION_1_0;
    PFN_vkEnumerateInstanceVersion enumerateVersion =
            (PFN_vkEnumerateInstanceVersion) vkGetInstanceProcAddr(VK_NULL_HANDLE,
                    "vkEnumerateInstanceVersion");
    uint32_t loaderApi = 0;
    if (enumerateVersion != NULL && enumerateVersion(&loaderApi) == VK_SUCCESS) {
        if (loaderApi < VK_API_VERSION_1_0) {
            instanceApi = loaderApi;
        } else if (loaderApi > VK_API_VERSION_1_1) {
            instanceApi = VK_API_VERSION_1_1;
        } else {
            instanceApi = loaderApi;
        }
    }

    /* On a 1.0 instance the driver name needs VK_KHR_get_physical_device_properties2; it is enabled
     * only when the loader lists it, and its absence costs the name, not the device list. */
    const char *enabledExtension = NULL;
    if (instanceApi < VK_API_VERSION_1_1
            && has_instance_extension("VK_KHR_get_physical_device_properties2")) {
        enabledExtension = "VK_KHR_get_physical_device_properties2";
    }

    VkApplicationInfo application;
    memset(&application, 0, sizeof(application));
    application.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application.pApplicationName = "ZeroHourReforged";
    application.applicationVersion = 1;
    application.pEngineName = "ZeroHourReforged";
    application.engineVersion = 1;
    application.apiVersion = instanceApi;

    VkInstanceCreateInfo createInfo;
    memset(&createInfo, 0, sizeof(createInfo));
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &application;
    if (enabledExtension != NULL) {
        createInfo.enabledExtensionCount = 1;
        createInfo.ppEnabledExtensionNames = &enabledExtension;
    }

    VkInstance instance = VK_NULL_HANDLE;
    VkResult result = vkCreateInstance(&createInfo, NULL, &instance);
    if (result != VK_SUCCESS || instance == VK_NULL_HANDLE) {
        if (result == VK_SUCCESS) {
            result = VK_ERROR_INITIALIZATION_FAILED;
        }
        return build_failure(env, "create-instance-failed", result, instanceApi);
    }

    uint32_t count = 0;
    VkPhysicalDevice *devices = NULL;
    result = enumerate_physical_devices(instance, &count, &devices);
    if (result != VK_SUCCESS) {
        vkDestroyInstance(instance, NULL);
        return build_failure(env,
                result == VK_ERROR_OUT_OF_HOST_MEMORY ? "out-of-memory" : "enumerate-failed",
                result, instanceApi);
    }

    char header[256];
    Report report;
    report_init(&report, header, sizeof(header));
    report_append(&report, "probe=2\nstatus=%s\ndeviceCount=%u\ninstanceApi=%d\n",
            count == 0 ? "no-device" : "devices", (unsigned) count, (int) instanceApi);
    if (enabledExtension != NULL) {
        report_append(&report, "instanceExtension=%s\n", enabledExtension);
    }

    jobjectArray answer = build_result(env, header, instance, count, devices);
    free(devices);
    vkDestroyInstance(instance, NULL);
    return answer;
}

/* ---------------------------------------------------------------------------------------------
 * The frame test: the same loader, asked for work instead of a name.
 *
 * The enumeration above answers "what is this GPU".  The System page's renderer tests need the other
 * half of the same question - "what does it do, and how fast" - and in a lightweight test APK there
 * is no engine to ask, because the engine's probe is SDL_main inside libgenerals.so.  This function
 * is that half without the engine: it creates a logical device, allocates one offscreen image,
 * records a clear into it, submits it and waits for the fence, once per frame, and times the frames.
 *
 * What it measures, exactly: recording, submitting and waiting for one frame of GPU work with no
 * swapchain and no presentation.  That is the part a driver gets wrong when it is slow to start a
 * frame, and it is comparable between two runs on the same device.  It is not a game benchmark, and
 * the report says so on its own `method:` line, so nobody reads it as a frame rate the game would
 * reach.
 *
 * The image is cleared with VK_IMAGE_LAYOUT_UNDEFINED as the old layout every frame: the contents
 * are discarded, which makes a write-after-write barrier unnecessary, and the queue's own ordering
 * is the only dependency left.  A failure at any step names its stage in the report and tears down
 * whatever was created - the launcher shows that text verbatim, so a driver problem reads as a
 * driver problem instead of "the test failed".
 *
 * Build for the host with -DZH_FRAME_TEST_HOST to get a main() that runs it against the machine's
 * own Vulkan driver: that is how this file is checked on a machine with no NDK.
 * ------------------------------------------------------------------------------------------- */

/** One 720p frame: the size the game itself draws at on this port's phones, so the number the report
 * carries is fill and memory bandwidth per frame rather than the cost of an empty submission. */
#define FRAME_TEST_WIDTH 1280
#define FRAME_TEST_HEIGHT 720
#define FRAME_TEST_DEFAULT_FRAMES 120
#define FRAME_TEST_MAX_FRAMES 600

static int64_t frame_now_nanos(void) {
    struct timespec now;
    memset(&now, 0, sizeof(now));
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) {
        return 0;
    }
    return (int64_t) now.tv_sec * 1000000000LL + (int64_t) now.tv_nsec;
}

/** The queue family that can clear an image, or -1 when the device has none (a compute-only one). */
static int32_t frame_graphics_family(VkPhysicalDevice device) {
    uint32_t count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(device, &count, NULL);
    if (count == 0) {
        return -1;
    }
    VkQueueFamilyProperties *families = calloc(count, sizeof(VkQueueFamilyProperties));
    if (families == NULL) {
        return -1;
    }
    vkGetPhysicalDeviceQueueFamilyProperties(device, &count, families);
    int32_t chosen = -1;
    for (uint32_t i = 0; i < count; i++) {
        if ((families[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) != 0 && families[i].queueCount > 0) {
            chosen = (int32_t) i;
            break;
        }
    }
    free(families);
    return chosen;
}

/** A memory type index the image may use, or -1 when the device offers none. */
static int32_t frame_memory_type(VkPhysicalDevice device, uint32_t typeBits) {
    VkPhysicalDeviceMemoryProperties memory;
    memset(&memory, 0, sizeof(memory));
    vkGetPhysicalDeviceMemoryProperties(device, &memory);
    int32_t anyType = -1;
    for (uint32_t i = 0; i < memory.memoryTypeCount; i++) {
        if ((typeBits & (1u << i)) == 0) {
            continue;
        }
        if (anyType < 0) {
            anyType = (int32_t) i;
        }
        if ((memory.memoryTypes[i].propertyFlags & VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) != 0) {
            return (int32_t) i;
        }
    }
    return anyType;
}

/** Writes a failure in the report protocol and returns 0, so every exit path looks the same. */
static int frame_fail(Report *report, const char *stage, const char *detail, VkResult result) {
    report_append(report, "FAIL\nbackend: vulkan\nstage: %s\n", stage);
    if (detail != NULL && detail[0] != '\0') {
        report_append(report, "error: %s\n", detail);
    }
    if (result != VK_SUCCESS) {
        report_append(report, "vkResult=%d\n", (int) result);
        const char *name = vk_result_name(result);
        if (name != NULL) {
            report_append(report, "vkResultName=%s\n", name);
        }
    }
    return 0;
}

/** Releases everything the frame test created, in the reverse order of its creation. */
static void frame_destroy(VkDevice device, VkCommandPool pool, VkFence fence, VkDeviceMemory memory,
        VkImage image, VkInstance instance) {
    if (device == VK_NULL_HANDLE) {
        if (instance != VK_NULL_HANDLE) {
            vkDestroyInstance(instance, NULL);
        }
        return;
    }
    if (fence != VK_NULL_HANDLE) {
        vkDestroyFence(device, fence, NULL);
    }
    if (pool != VK_NULL_HANDLE) {
        vkDestroyCommandPool(device, pool, NULL);
    }
    if (memory != VK_NULL_HANDLE) {
        vkFreeMemory(device, memory, NULL);
    }
    if (image != VK_NULL_HANDLE) {
        vkDestroyImage(device, image, NULL);
    }
    vkDestroyDevice(device, NULL);
    if (instance != VK_NULL_HANDLE) {
        vkDestroyInstance(instance, NULL);
    }
}

/** Runs the frame test and writes its report into out.  Returns 1 when every frame ran. */
static int run_vulkan_frame_test(int frames, char *out, size_t capacity) {
    Report report;
    report_init(&report, out, capacity);
    if (frames <= 0) {
        frames = FRAME_TEST_DEFAULT_FRAMES;
    }
    if (frames > FRAME_TEST_MAX_FRAMES) {
        frames = FRAME_TEST_MAX_FRAMES;
    }

    uint32_t instanceApi = VK_API_VERSION_1_0;
    PFN_vkEnumerateInstanceVersion enumerateVersion =
            (PFN_vkEnumerateInstanceVersion) vkGetInstanceProcAddr(VK_NULL_HANDLE,
                    "vkEnumerateInstanceVersion");
    uint32_t loaderApi = 0;
    if (enumerateVersion != NULL && enumerateVersion(&loaderApi) == VK_SUCCESS) {
        instanceApi = loaderApi < VK_API_VERSION_1_0 ? loaderApi
                : (loaderApi > VK_API_VERSION_1_1 ? VK_API_VERSION_1_1 : loaderApi);
    }

    VkApplicationInfo application;
    memset(&application, 0, sizeof(application));
    application.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    application.pApplicationName = "ZeroHourReforged";
    application.applicationVersion = 1;
    application.pEngineName = "ZeroHourReforged";
    application.engineVersion = 1;
    application.apiVersion = instanceApi;

    VkInstanceCreateInfo createInfo;
    memset(&createInfo, 0, sizeof(createInfo));
    createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    createInfo.pApplicationInfo = &application;

    VkInstance instance = VK_NULL_HANDLE;
    VkResult result = vkCreateInstance(&createInfo, NULL, &instance);
    if (result != VK_SUCCESS || instance == VK_NULL_HANDLE) {
        return frame_fail(&report, "create instance", "vkCreateInstance",
                result == VK_SUCCESS ? VK_ERROR_INITIALIZATION_FAILED : result);
    }

    uint32_t deviceCount = 0;
    VkPhysicalDevice *devices = NULL;
    result = enumerate_physical_devices(instance, &deviceCount, &devices);
    if (result != VK_SUCCESS) {
        frame_destroy(VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE,
                VK_NULL_HANDLE, instance);
        return frame_fail(&report, "enumerate devices", "vkEnumeratePhysicalDevices", result);
    }
    if (deviceCount == 0) {
        free(devices);
        frame_destroy(VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE,
                VK_NULL_HANDLE, instance);
        report_append(&report, "UNSUPPORTED\nbackend: vulkan\n"
                "reason: the Vulkan loader lists no physical device\n");
        return 0;
    }

    VkPhysicalDevice physical = VK_NULL_HANDLE;
    int32_t family = -1;
    for (uint32_t i = 0; i < deviceCount; i++) {
        int32_t candidate = frame_graphics_family(devices[i]);
        if (candidate >= 0) {
            physical = devices[i];
            family = candidate;
            break;
        }
    }
    free(devices);
    if (physical == VK_NULL_HANDLE) {
        frame_destroy(VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE,
                VK_NULL_HANDLE, instance);
        report_append(&report, "UNSUPPORTED\nbackend: vulkan\n"
                "reason: no physical device has a graphics queue\n");
        return 0;
    }

    VkPhysicalDeviceProperties properties;
    memset(&properties, 0, sizeof(properties));
    vkGetPhysicalDeviceProperties(physical, &properties);

    float priority = 1.0f;
    VkDeviceQueueCreateInfo queueInfo;
    memset(&queueInfo, 0, sizeof(queueInfo));
    queueInfo.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    queueInfo.queueFamilyIndex = (uint32_t) family;
    queueInfo.queueCount = 1;
    queueInfo.pQueuePriorities = &priority;

    VkDeviceCreateInfo deviceInfo;
    memset(&deviceInfo, 0, sizeof(deviceInfo));
    deviceInfo.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    deviceInfo.queueCreateInfoCount = 1;
    deviceInfo.pQueueCreateInfos = &queueInfo;

    VkDevice device = VK_NULL_HANDLE;
    result = vkCreateDevice(physical, &deviceInfo, NULL, &device);
    if (result != VK_SUCCESS || device == VK_NULL_HANDLE) {
        frame_destroy(VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE,
                VK_NULL_HANDLE, instance);
        return frame_fail(&report, "create device", "vkCreateDevice",
                result == VK_SUCCESS ? VK_ERROR_INITIALIZATION_FAILED : result);
    }

    VkQueue queue = VK_NULL_HANDLE;
    vkGetDeviceQueue(device, (uint32_t) family, 0, &queue);

    /* One offscreen colour image: the smallest thing a driver still has to schedule per frame. */
    VkImageCreateInfo imageInfo;
    memset(&imageInfo, 0, sizeof(imageInfo));
    imageInfo.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    imageInfo.imageType = VK_IMAGE_TYPE_2D;
    imageInfo.format = VK_FORMAT_R8G8B8A8_UNORM;
    imageInfo.extent.width = FRAME_TEST_WIDTH;
    imageInfo.extent.height = FRAME_TEST_HEIGHT;
    imageInfo.extent.depth = 1;
    imageInfo.mipLevels = 1;
    imageInfo.arrayLayers = 1;
    imageInfo.samples = VK_SAMPLE_COUNT_1_BIT;
    imageInfo.tiling = VK_IMAGE_TILING_OPTIMAL;
    imageInfo.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT;
    imageInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    imageInfo.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

    VkImage image = VK_NULL_HANDLE;
    result = vkCreateImage(device, &imageInfo, NULL, &image);
    if (result != VK_SUCCESS || image == VK_NULL_HANDLE) {
        frame_destroy(device, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE,
                instance);
        return frame_fail(&report, "create image", "vkCreateImage",
                result == VK_SUCCESS ? VK_ERROR_INITIALIZATION_FAILED : result);
    }

    VkMemoryRequirements requirements;
    memset(&requirements, 0, sizeof(requirements));
    vkGetImageMemoryRequirements(device, image, &requirements);
    int32_t memoryType = frame_memory_type(physical, requirements.memoryTypeBits);
    if (memoryType < 0) {
        frame_destroy(device, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, image, instance);
        return frame_fail(&report, "allocate memory", "no memory type the image may use",
                VK_SUCCESS);
    }

    VkMemoryAllocateInfo allocate;
    memset(&allocate, 0, sizeof(allocate));
    allocate.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    allocate.allocationSize = requirements.size;
    allocate.memoryTypeIndex = (uint32_t) memoryType;

    VkDeviceMemory memory = VK_NULL_HANDLE;
    result = vkAllocateMemory(device, &allocate, NULL, &memory);
    if (result != VK_SUCCESS || memory == VK_NULL_HANDLE) {
        frame_destroy(device, VK_NULL_HANDLE, VK_NULL_HANDLE, VK_NULL_HANDLE, image, instance);
        return frame_fail(&report, "allocate memory", "vkAllocateMemory",
                result == VK_SUCCESS ? VK_ERROR_OUT_OF_DEVICE_MEMORY : result);
    }
    result = vkBindImageMemory(device, image, memory, 0);
    if (result != VK_SUCCESS) {
        frame_destroy(device, VK_NULL_HANDLE, VK_NULL_HANDLE, memory, image, instance);
        return frame_fail(&report, "bind memory", "vkBindImageMemory", result);
    }

    VkCommandPoolCreateInfo poolInfo;
    memset(&poolInfo, 0, sizeof(poolInfo));
    poolInfo.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    poolInfo.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    poolInfo.queueFamilyIndex = (uint32_t) family;

    VkCommandPool pool = VK_NULL_HANDLE;
    VkCommandBuffer command = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    result = vkCreateCommandPool(device, &poolInfo, NULL, &pool);
    if (result == VK_SUCCESS) {
        VkCommandBufferAllocateInfo bufferInfo;
        memset(&bufferInfo, 0, sizeof(bufferInfo));
        bufferInfo.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
        bufferInfo.commandPool = pool;
        bufferInfo.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
        bufferInfo.commandBufferCount = 1;
        result = vkAllocateCommandBuffers(device, &bufferInfo, &command);
    }
    if (result == VK_SUCCESS) {
        VkFenceCreateInfo fenceInfo;
        memset(&fenceInfo, 0, sizeof(fenceInfo));
        fenceInfo.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
        result = vkCreateFence(device, &fenceInfo, NULL, &fence);
    }
    if (result != VK_SUCCESS) {
        frame_destroy(device, pool, fence, memory, image, instance);
        return frame_fail(&report, "prepare frames", "command pool, command buffer or fence",
                result);
    }

    int64_t totalNanos = 0;
    int64_t worstNanos = 0;
    int completed = 0;
    int failed = 0;

    VkImageSubresourceRange range;
    memset(&range, 0, sizeof(range));
    range.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    range.levelCount = 1;
    range.layerCount = 1;

    VkClearColorValue colour;
    memset(&colour, 0, sizeof(colour));
    colour.float32[0] = 0.25f;
    colour.float32[1] = 0.5f;
    colour.float32[2] = 0.75f;
    colour.float32[3] = 1.0f;

    for (int frame = 0; frame < frames; frame++) {
        int64_t started = frame_now_nanos();
        result = vkResetCommandBuffer(command, 0);
        if (result != VK_SUCCESS) {
            frame_fail(&report, "record frame", "vkResetCommandBuffer", result);
            failed = 1;
            break;
        }
        VkCommandBufferBeginInfo begin;
        memset(&begin, 0, sizeof(begin));
        begin.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
        begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
        result = vkBeginCommandBuffer(command, &begin);
        if (result != VK_SUCCESS) {
            frame_fail(&report, "record frame", "vkBeginCommandBuffer", result);
            failed = 1;
            break;
        }
        VkImageMemoryBarrier barrier;
        memset(&barrier, 0, sizeof(barrier));
        barrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
        barrier.srcAccessMask = 0;
        barrier.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        barrier.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        barrier.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        barrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        barrier.image = image;
        barrier.subresourceRange = range;
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, NULL, 0, NULL, 1, &barrier);
        vkCmdClearColorImage(command, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &colour, 1,
                &range);
        result = vkEndCommandBuffer(command);
        if (result != VK_SUCCESS) {
            frame_fail(&report, "record frame", "vkEndCommandBuffer", result);
            failed = 1;
            break;
        }
        result = vkResetFences(device, 1, &fence);
        if (result != VK_SUCCESS) {
            frame_fail(&report, "submit frame", "vkResetFences", result);
            failed = 1;
            break;
        }
        VkSubmitInfo submit;
        memset(&submit, 0, sizeof(submit));
        submit.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        submit.commandBufferCount = 1;
        submit.pCommandBuffers = &command;
        result = vkQueueSubmit(queue, 1, &submit, fence);
        if (result != VK_SUCCESS) {
            frame_fail(&report, "submit frame", "vkQueueSubmit", result);
            failed = 1;
            break;
        }
        /* Waiting for the GPU, not for the call: a submission that returns before the work is done
         * would time the driver's queue instead of the frame. */
        result = vkWaitForFences(device, 1, &fence, VK_TRUE, 5000000000ULL);
        int64_t elapsed = frame_now_nanos() - started;
        if (result != VK_SUCCESS) {
            frame_fail(&report, "wait for frame",
                    result == VK_TIMEOUT ? "the GPU did not finish a frame within 5 s"
                                         : "vkWaitForFences", result);
            failed = 1;
            break;
        }
        if (elapsed > 0) {
            totalNanos += elapsed;
            if (elapsed > worstNanos) {
                worstNanos = elapsed;
            }
        }
        completed++;
    }

    frame_destroy(device, pool, fence, memory, image, instance);
    if (failed) {
        return 0;
    }

    double averageMillis = ((double) totalNanos / (double) completed) / 1000000.0;
    double worstMillis = (double) worstNanos / 1000000.0;
    double framesPerSecond = averageMillis > 0.0 ? 1000.0 / averageMillis : 0.0;
    report_append(&report,
            "PASS\nbackend: vulkan\ndevice: %s\napi: %u.%u.%u\ndriver: %u.%u.%u\n"
            "size: %dx%d\nframes: %d\nframe ms: %.2f\nworst frame ms: %.2f\nfps: %.1f\n"
            "method: record, submit and wait per frame, offscreen clear, no presentation\n",
            properties.deviceName,
            (unsigned) VK_VERSION_MAJOR(properties.apiVersion),
            (unsigned) VK_VERSION_MINOR(properties.apiVersion),
            (unsigned) VK_VERSION_PATCH(properties.apiVersion),
            (unsigned) ((properties.driverVersion >> 22) & 0x7Fu),
            (unsigned) ((properties.driverVersion >> 12) & 0x3FFu),
            (unsigned) (properties.driverVersion & 0xFFFu),
            FRAME_TEST_WIDTH, FRAME_TEST_HEIGHT,
            completed, averageMillis, worstMillis, framesPerSecond);
    return 1;
}

JNIEXPORT jstring JNICALL
Java_com_ports_zerohourreforged_NativeVulkanProbe_nativeFrameTest(JNIEnv *env, jclass clazz,
        jint frames) {
    (void) clazz;
    char report[1024];
    run_vulkan_frame_test((int) frames, report, sizeof(report));
    return (*env)->NewStringUTF(env, report);
}

#ifdef ZH_FRAME_TEST_HOST
/* A host build of the same function, for machines with no NDK: it runs against the local Vulkan
 * driver and prints the report the launcher would show. */
int main(int argc, char **argv) {
    int frames = argc > 1 ? atoi(argv[1]) : FRAME_TEST_DEFAULT_FRAMES;
    char report[1024];
    int completed = run_vulkan_frame_test(frames, report, sizeof(report));
    fputs(report, stdout);
    return completed ? 0 : 1;
}
#endif
