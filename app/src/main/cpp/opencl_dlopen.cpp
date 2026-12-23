#define CL_TARGET_OPENCL_VERSION 220
#define CL_USE_DEPRECATED_OPENCL_1_2_APIS
#define CL_USE_DEPRECATED_OPENCL_2_0_APIS

#include <CL/cl.h>
#include <dlfcn.h>
#include <mutex>
#include <android/log.h>

#define OCL_TAG "CampfireOpenCL"
#define OCL_LOGI(...) __android_log_print(ANDROID_LOG_INFO, OCL_TAG, __VA_ARGS__)
#define OCL_LOGW(...) __android_log_print(ANDROID_LOG_WARN, OCL_TAG, __VA_ARGS__)

namespace {

void* g_opencl_handle = nullptr;
std::once_flag g_opencl_once;

void ensure_opencl_loaded() {
    std::call_once(g_opencl_once, []() {
        const char* paths[] = {
            "libOpenCL.so",
            "/system/vendor/lib64/libOpenCL.so",
            "/vendor/lib64/libOpenCL.so",
            "/system/lib64/libOpenCL.so",
            "libOpenCL-pixel.so",
            "libGLES_mali.so",
            "/system/vendor/lib64/egl/libGLES_mali.so",
            "/vendor/lib64/egl/libGLES_mali.so"
        };
        for (const char* path : paths) {
            g_opencl_handle = dlopen(path, RTLD_NOW | RTLD_LOCAL);
            if (g_opencl_handle != nullptr) {
                OCL_LOGI("Loaded OpenCL runtime from %s", path);
                return;
            }
        }
        OCL_LOGW("OpenCL runtime shared library not found on this device");
    });
}

template <typename FuncPtr>
FuncPtr load_cl_sym(const char* name) {
    ensure_opencl_loaded();
    if (!g_opencl_handle) return nullptr;
    return reinterpret_cast<FuncPtr>(dlsym(g_opencl_handle, name));
}

} // namespace

#define RESOLVE_CL(func) \
    static auto fn = load_cl_sym<decltype(&::func)>(#func)

extern "C" {

CL_API_ENTRY cl_int CL_API_CALL
clGetPlatformIDs(cl_uint num_entries, cl_platform_id* platforms, cl_uint* num_platforms) {
    RESOLVE_CL(clGetPlatformIDs);
    if (!fn) {
        if (num_platforms) *num_platforms = 0;
        return -1001; // CL_PLATFORM_NOT_FOUND_KHR
    }
    return fn(num_entries, platforms, num_platforms);
}

CL_API_ENTRY cl_int CL_API_CALL
clGetPlatformInfo(cl_platform_id platform, cl_platform_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetPlatformInfo);
    return fn ? fn(platform, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_PLATFORM;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetDeviceIDs(cl_platform_id platform, cl_device_type device_type, cl_uint num_entries, cl_device_id* devices, cl_uint* num_devices) {
    RESOLVE_CL(clGetDeviceIDs);
    return fn ? fn(platform, device_type, num_entries, devices, num_devices) : CL_DEVICE_NOT_FOUND;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetDeviceInfo(cl_device_id device, cl_device_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetDeviceInfo);
    return fn ? fn(device, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_DEVICE;
}

CL_API_ENTRY cl_context CL_API_CALL
clCreateContext(const cl_context_properties* properties, cl_uint num_devices, const cl_device_id* devices,
                void (CL_CALLBACK* pfn_notify)(const char*, const void*, size_t, void*), void* user_data, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateContext);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_PLATFORM; return nullptr; }
    return fn(properties, num_devices, devices, pfn_notify, user_data, errcode_ret);
}

CL_API_ENTRY cl_context CL_API_CALL
clCreateContextFromType(const cl_context_properties* properties, cl_device_type device_type,
                        void (CL_CALLBACK* pfn_notify)(const char*, const void*, size_t, void*), void* user_data, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateContextFromType);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_PLATFORM; return nullptr; }
    return fn(properties, device_type, pfn_notify, user_data, errcode_ret);
}

CL_API_ENTRY cl_int CL_API_CALL clRetainContext(cl_context context) {
    RESOLVE_CL(clRetainContext);
    return fn ? fn(context) : CL_INVALID_CONTEXT;
}

CL_API_ENTRY cl_int CL_API_CALL clReleaseContext(cl_context context) {
    RESOLVE_CL(clReleaseContext);
    return fn ? fn(context) : CL_INVALID_CONTEXT;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetContextInfo(cl_context context, cl_context_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetContextInfo);
    return fn ? fn(context, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_CONTEXT;
}

CL_API_ENTRY cl_command_queue CL_API_CALL
clCreateCommandQueue(cl_context context, cl_device_id device, cl_command_queue_properties properties, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateCommandQueue);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_CONTEXT; return nullptr; }
    return fn(context, device, properties, errcode_ret);
}

CL_API_ENTRY cl_command_queue CL_API_CALL
clCreateCommandQueueWithProperties(cl_context context, cl_device_id device, const cl_queue_properties* properties, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateCommandQueueWithProperties);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_CONTEXT; return nullptr; }
    return fn(context, device, properties, errcode_ret);
}

CL_API_ENTRY cl_int CL_API_CALL clRetainCommandQueue(cl_command_queue command_queue) {
    RESOLVE_CL(clRetainCommandQueue);
    return fn ? fn(command_queue) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL clReleaseCommandQueue(cl_command_queue command_queue) {
    RESOLVE_CL(clReleaseCommandQueue);
    return fn ? fn(command_queue) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetCommandQueueInfo(cl_command_queue command_queue, cl_command_queue_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetCommandQueueInfo);
    return fn ? fn(command_queue, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_mem CL_API_CALL
clCreateBuffer(cl_context context, cl_mem_flags flags, size_t size, void* host_ptr, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateBuffer);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_CONTEXT; return nullptr; }
    return fn(context, flags, size, host_ptr, errcode_ret);
}

CL_API_ENTRY cl_mem CL_API_CALL
clCreateSubBuffer(cl_mem buffer, cl_mem_flags flags, cl_buffer_create_type buffer_create_type, const void* buffer_create_info, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateSubBuffer);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_MEM_OBJECT; return nullptr; }
    return fn(buffer, flags, buffer_create_type, buffer_create_info, errcode_ret);
}

CL_API_ENTRY cl_mem CL_API_CALL
clCreateImage(cl_context context, cl_mem_flags flags, const cl_image_format* image_format, const cl_image_desc* image_desc, void* host_ptr, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateImage);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_OPERATION; return nullptr; }
    return fn(context, flags, image_format, image_desc, host_ptr, errcode_ret);
}

CL_API_ENTRY cl_mem CL_API_CALL
clCreateImage2D(cl_context context, cl_mem_flags flags, const cl_image_format* image_format, size_t image_width, size_t image_height, size_t image_row_pitch, void* host_ptr, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateImage2D);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_OPERATION; return nullptr; }
    return fn(context, flags, image_format, image_width, image_height, image_row_pitch, host_ptr, errcode_ret);
}

CL_API_ENTRY cl_int CL_API_CALL clRetainMemObject(cl_mem memobj) {
    RESOLVE_CL(clRetainMemObject);
    return fn ? fn(memobj) : CL_INVALID_MEM_OBJECT;
}

CL_API_ENTRY cl_int CL_API_CALL clReleaseMemObject(cl_mem memobj) {
    RESOLVE_CL(clReleaseMemObject);
    return fn ? fn(memobj) : CL_INVALID_MEM_OBJECT;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetMemObjectInfo(cl_mem memobj, cl_mem_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetMemObjectInfo);
    return fn ? fn(memobj, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_MEM_OBJECT;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetImageInfo(cl_mem image, cl_image_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetImageInfo);
    return fn ? fn(image, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_MEM_OBJECT;
}

CL_API_ENTRY cl_program CL_API_CALL
clCreateProgramWithSource(cl_context context, cl_uint count, const char** strings, const size_t* lengths, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateProgramWithSource);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_CONTEXT; return nullptr; }
    return fn(context, count, strings, lengths, errcode_ret);
}

CL_API_ENTRY cl_program CL_API_CALL
clCreateProgramWithBinary(cl_context context, cl_uint num_devices, const cl_device_id* device_list, const size_t* lengths,
                          const unsigned char** binaries, cl_int* binary_status, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateProgramWithBinary);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_CONTEXT; return nullptr; }
    return fn(context, num_devices, device_list, lengths, binaries, binary_status, errcode_ret);
}

CL_API_ENTRY cl_int CL_API_CALL clRetainProgram(cl_program program) {
    RESOLVE_CL(clRetainProgram);
    return fn ? fn(program) : CL_INVALID_PROGRAM;
}

CL_API_ENTRY cl_int CL_API_CALL clReleaseProgram(cl_program program) {
    RESOLVE_CL(clReleaseProgram);
    return fn ? fn(program) : CL_INVALID_PROGRAM;
}

CL_API_ENTRY cl_int CL_API_CALL
clBuildProgram(cl_program program, cl_uint num_devices, const cl_device_id* device_list, const char* options,
               void (CL_CALLBACK* pfn_notify)(cl_program, void*), void* user_data) {
    RESOLVE_CL(clBuildProgram);
    return fn ? fn(program, num_devices, device_list, options, pfn_notify, user_data) : CL_INVALID_PROGRAM;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetProgramInfo(cl_program program, cl_program_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetProgramInfo);
    return fn ? fn(program, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_PROGRAM;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetProgramBuildInfo(cl_program program, cl_device_id device, cl_program_build_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetProgramBuildInfo);
    return fn ? fn(program, device, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_PROGRAM;
}

CL_API_ENTRY cl_kernel CL_API_CALL
clCreateKernel(cl_program program, const char* kernel_name, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateKernel);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_PROGRAM; return nullptr; }
    return fn(program, kernel_name, errcode_ret);
}

CL_API_ENTRY cl_int CL_API_CALL
clCreateKernelsInProgram(cl_program program, cl_uint num_kernels, cl_kernel* kernels, cl_uint* num_kernels_ret) {
    RESOLVE_CL(clCreateKernelsInProgram);
    return fn ? fn(program, num_kernels, kernels, num_kernels_ret) : CL_INVALID_PROGRAM;
}

CL_API_ENTRY cl_int CL_API_CALL clRetainKernel(cl_kernel kernel) {
    RESOLVE_CL(clRetainKernel);
    return fn ? fn(kernel) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL clReleaseKernel(cl_kernel kernel) {
    RESOLVE_CL(clReleaseKernel);
    return fn ? fn(kernel) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL
clSetKernelArg(cl_kernel kernel, cl_uint arg_index, size_t arg_size, const void* arg_value) {
    RESOLVE_CL(clSetKernelArg);
    return fn ? fn(kernel, arg_index, arg_size, arg_value) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL
clSetKernelArgSVMPointer(cl_kernel kernel, cl_uint arg_index, const void* arg_value) {
    RESOLVE_CL(clSetKernelArgSVMPointer);
    return fn ? fn(kernel, arg_index, arg_value) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL
clSetKernelExecInfo(cl_kernel kernel, cl_kernel_exec_info param_name, size_t param_value_size, const void* param_value) {
    RESOLVE_CL(clSetKernelExecInfo);
    return fn ? fn(kernel, param_name, param_value_size, param_value) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetKernelInfo(cl_kernel kernel, cl_kernel_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetKernelInfo);
    return fn ? fn(kernel, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetKernelWorkGroupInfo(cl_kernel kernel, cl_device_id device, cl_kernel_work_group_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetKernelWorkGroupInfo);
    return fn ? fn(kernel, device, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetKernelSubGroupInfo(cl_kernel kernel, cl_device_id device, cl_kernel_sub_group_info param_name, size_t input_value_size, const void* input_value, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetKernelSubGroupInfo);
    return fn ? fn(kernel, device, param_name, input_value_size, input_value, param_value_size, param_value, param_value_size_ret) : CL_INVALID_KERNEL;
}

CL_API_ENTRY cl_int CL_API_CALL clWaitForEvents(cl_uint num_events, const cl_event* event_list) {
    RESOLVE_CL(clWaitForEvents);
    return fn ? fn(num_events, event_list) : CL_INVALID_EVENT;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetEventInfo(cl_event event, cl_event_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetEventInfo);
    return fn ? fn(event, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_EVENT;
}

CL_API_ENTRY cl_event CL_API_CALL clCreateUserEvent(cl_context context, cl_int* errcode_ret) {
    RESOLVE_CL(clCreateUserEvent);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_CONTEXT; return nullptr; }
    return fn(context, errcode_ret);
}

CL_API_ENTRY cl_int CL_API_CALL clRetainEvent(cl_event event) {
    RESOLVE_CL(clRetainEvent);
    return fn ? fn(event) : CL_INVALID_EVENT;
}

CL_API_ENTRY cl_int CL_API_CALL clReleaseEvent(cl_event event) {
    RESOLVE_CL(clReleaseEvent);
    return fn ? fn(event) : CL_INVALID_EVENT;
}

CL_API_ENTRY cl_int CL_API_CALL clSetUserEventStatus(cl_event event, cl_int execution_status) {
    RESOLVE_CL(clSetUserEventStatus);
    return fn ? fn(event, execution_status) : CL_INVALID_EVENT;
}

CL_API_ENTRY cl_int CL_API_CALL
clGetEventProfilingInfo(cl_event event, cl_profiling_info param_name, size_t param_value_size, void* param_value, size_t* param_value_size_ret) {
    RESOLVE_CL(clGetEventProfilingInfo);
    return fn ? fn(event, param_name, param_value_size, param_value, param_value_size_ret) : CL_INVALID_EVENT;
}

CL_API_ENTRY cl_int CL_API_CALL clFlush(cl_command_queue command_queue) {
    RESOLVE_CL(clFlush);
    return fn ? fn(command_queue) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL clFinish(cl_command_queue command_queue) {
    RESOLVE_CL(clFinish);
    return fn ? fn(command_queue) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueReadBuffer(cl_command_queue command_queue, cl_mem buffer, cl_bool blocking_read, size_t offset, size_t size, void* ptr,
                    cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueReadBuffer);
    return fn ? fn(command_queue, buffer, blocking_read, offset, size, ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueReadBufferRect(cl_command_queue command_queue, cl_mem buffer, cl_bool blocking_read, const size_t* buffer_origin, const size_t* host_origin,
                        const size_t* region, size_t buffer_row_pitch, size_t buffer_slice_pitch, size_t host_row_pitch, size_t host_slice_pitch,
                        void* ptr, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueReadBufferRect);
    return fn ? fn(command_queue, buffer, blocking_read, buffer_origin, host_origin, region, buffer_row_pitch, buffer_slice_pitch, host_row_pitch, host_slice_pitch, ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueWriteBuffer(cl_command_queue command_queue, cl_mem buffer, cl_bool blocking_write, size_t offset, size_t size, const void* ptr,
                     cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueWriteBuffer);
    return fn ? fn(command_queue, buffer, blocking_write, offset, size, ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueWriteBufferRect(cl_command_queue command_queue, cl_mem buffer, cl_bool blocking_write, const size_t* buffer_origin, const size_t* host_origin,
                         const size_t* region, size_t buffer_row_pitch, size_t buffer_slice_pitch, size_t host_row_pitch, size_t host_slice_pitch,
                         const void* ptr, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueWriteBufferRect);
    return fn ? fn(command_queue, buffer, blocking_write, buffer_origin, host_origin, region, buffer_row_pitch, buffer_slice_pitch, host_row_pitch, host_slice_pitch, ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueFillBuffer(cl_command_queue command_queue, cl_mem buffer, const void* pattern, size_t pattern_size, size_t offset, size_t size,
                    cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueFillBuffer);
    return fn ? fn(command_queue, buffer, pattern, pattern_size, offset, size, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueCopyBuffer(cl_command_queue command_queue, cl_mem src_buffer, cl_mem dst_buffer, size_t src_offset, size_t dst_offset, size_t size,
                    cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueCopyBuffer);
    return fn ? fn(command_queue, src_buffer, dst_buffer, src_offset, dst_offset, size, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueCopyBufferRect(cl_command_queue command_queue, cl_mem src_buffer, cl_mem dst_buffer, const size_t* src_origin, const size_t* dst_origin,
                        const size_t* region, size_t src_row_pitch, size_t src_slice_pitch, size_t dst_row_pitch, size_t dst_slice_pitch,
                        cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueCopyBufferRect);
    return fn ? fn(command_queue, src_buffer, dst_buffer, src_origin, dst_origin, region, src_row_pitch, src_slice_pitch, dst_row_pitch, dst_slice_pitch, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueReadImage(cl_command_queue command_queue, cl_mem image, cl_bool blocking_read, const size_t* origin, const size_t* region,
                   size_t row_pitch, size_t slice_pitch, void* ptr, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueReadImage);
    return fn ? fn(command_queue, image, blocking_read, origin, region, row_pitch, slice_pitch, ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueWriteImage(cl_command_queue command_queue, cl_mem image, cl_bool blocking_write, const size_t* origin, const size_t* region,
                    size_t input_row_pitch, size_t input_slice_pitch, const void* ptr, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueWriteImage);
    return fn ? fn(command_queue, image, blocking_write, origin, region, input_row_pitch, input_slice_pitch, ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueFillImage(cl_command_queue command_queue, cl_mem image, const void* fill_color, const size_t* origin, const size_t* region,
                   cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueFillImage);
    return fn ? fn(command_queue, image, fill_color, origin, region, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueCopyImage(cl_command_queue command_queue, cl_mem src_image, cl_mem dst_image, const size_t* src_origin, const size_t* dst_origin,
                   const size_t* region, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueCopyImage);
    return fn ? fn(command_queue, src_image, dst_image, src_origin, dst_origin, region, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueCopyImageToBuffer(cl_command_queue command_queue, cl_mem src_image, cl_mem dst_buffer, const size_t* src_origin, const size_t* region,
                           size_t dst_offset, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueCopyImageToBuffer);
    return fn ? fn(command_queue, src_image, dst_buffer, src_origin, region, dst_offset, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueCopyBufferToImage(cl_command_queue command_queue, cl_mem src_buffer, cl_mem dst_image, size_t src_offset, const size_t* dst_origin,
                           const size_t* region, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueCopyBufferToImage);
    return fn ? fn(command_queue, src_buffer, dst_image, src_offset, dst_origin, region, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY void* CL_API_CALL
clEnqueueMapBuffer(cl_command_queue command_queue, cl_mem buffer, cl_bool blocking_map, cl_map_flags map_flags, size_t offset, size_t size,
                   cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event, cl_int* errcode_ret) {
    RESOLVE_CL(clEnqueueMapBuffer);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_COMMAND_QUEUE; return nullptr; }
    return fn(command_queue, buffer, blocking_map, map_flags, offset, size, num_events_in_wait_list, event_wait_list, event, errcode_ret);
}

CL_API_ENTRY void* CL_API_CALL
clEnqueueMapImage(cl_command_queue command_queue, cl_mem image, cl_bool blocking_map, cl_map_flags map_flags, const size_t* origin, const size_t* region,
                  size_t* image_row_pitch, size_t* image_slice_pitch, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event, cl_int* errcode_ret) {
    RESOLVE_CL(clEnqueueMapImage);
    if (!fn) { if (errcode_ret) *errcode_ret = CL_INVALID_COMMAND_QUEUE; return nullptr; }
    return fn(command_queue, image, blocking_map, map_flags, origin, region, image_row_pitch, image_slice_pitch, num_events_in_wait_list, event_wait_list, event, errcode_ret);
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueUnmapMemObject(cl_command_queue command_queue, cl_mem memobj, void* mapped_ptr, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueUnmapMemObject);
    return fn ? fn(command_queue, memobj, mapped_ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueNDRangeKernel(cl_command_queue command_queue, cl_kernel kernel, cl_uint work_dim, const size_t* global_work_offset,
                       const size_t* global_work_size, const size_t* local_work_size, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueNDRangeKernel);
    return fn ? fn(command_queue, kernel, work_dim, global_work_offset, global_work_size, local_work_size, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueMarkerWithWaitList(cl_command_queue command_queue, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueMarkerWithWaitList);
    return fn ? fn(command_queue, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueBarrierWithWaitList(cl_command_queue command_queue, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueBarrierWithWaitList);
    return fn ? fn(command_queue, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY void* CL_API_CALL clSVMAlloc(cl_context context, cl_svm_mem_flags flags, size_t size, cl_uint alignment) {
    RESOLVE_CL(clSVMAlloc);
    return fn ? fn(context, flags, size, alignment) : nullptr;
}

CL_API_ENTRY void CL_API_CALL clSVMFree(cl_context context, void* svm_pointer) {
    RESOLVE_CL(clSVMFree);
    if (fn) fn(context, svm_pointer);
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueSVMFree(cl_command_queue command_queue, cl_uint num_svm_pointers, void* svm_pointers[],
                 void (CL_CALLBACK* pfn_free_func)(cl_command_queue, cl_uint, void*[], void*), void* user_data,
                 cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueSVMFree);
    return fn ? fn(command_queue, num_svm_pointers, svm_pointers, pfn_free_func, user_data, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueSVMMemcpy(cl_command_queue command_queue, cl_bool blocking_copy, void* dst_ptr, const void* src_ptr, size_t size,
                   cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueSVMMemcpy);
    return fn ? fn(command_queue, blocking_copy, dst_ptr, src_ptr, size, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueSVMMemFill(cl_command_queue command_queue, void* svm_ptr, const void* pattern, size_t pattern_size, size_t size,
                    cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueSVMMemFill);
    return fn ? fn(command_queue, svm_ptr, pattern, pattern_size, size, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueSVMMap(cl_command_queue command_queue, cl_bool blocking_map, cl_map_flags flags, void* svm_ptr, size_t size,
                cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueSVMMap);
    return fn ? fn(command_queue, blocking_map, flags, svm_ptr, size, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY cl_int CL_API_CALL
clEnqueueSVMUnmap(cl_command_queue command_queue, void* svm_ptr, cl_uint num_events_in_wait_list, const cl_event* event_wait_list, cl_event* event) {
    RESOLVE_CL(clEnqueueSVMUnmap);
    return fn ? fn(command_queue, svm_ptr, num_events_in_wait_list, event_wait_list, event) : CL_INVALID_COMMAND_QUEUE;
}

CL_API_ENTRY void* CL_API_CALL clGetExtensionFunctionAddress(const char* func_name) {
    RESOLVE_CL(clGetExtensionFunctionAddress);
    return fn ? fn(func_name) : nullptr;
}

CL_API_ENTRY void* CL_API_CALL clGetExtensionFunctionAddressForPlatform(cl_platform_id platform, const char* func_name) {
    RESOLVE_CL(clGetExtensionFunctionAddressForPlatform);
    return fn ? fn(platform, func_name) : nullptr;
}

} // extern "C"
