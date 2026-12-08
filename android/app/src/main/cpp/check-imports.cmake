# Fails the build if a native library imports a call that starts, replaces or traces a process, or loads a shared
# object, or exports anything but JNI entry points.
#
# ONNX Runtime's prebuilt libonnxruntime*.so (com.microsoft.onnxruntime:onnxruntime-android, Maven) is excepted from
# the exports rule and from dlopen/prctl: it ships its C API (OrtGetApiBase and the provider appenders) and links
# dlopen/prctl for custom-op loading and thread naming, none of which Hex calls on the code paths it uses. The rule
# keeps its teeth for everything else about it: fork, exec and system stay forbidden, as they do for every library.
#
# Google ML Kit Translation's prebuilt libtranslate_jni.so (com.google.mlkit:translate, translator mode's on-phone
# fallback) is excepted the same way and also from fork, which its bundled runtime links (the owner's choice,
# 2026-12-03); exec and system stay forbidden for it too.
get_filename_component(name "${LIB}" NAME)
set(prebuilt_offnx FALSE)
set(prebuilt_mlkit FALSE)
if(name MATCHES "^libonnxruntime")
    set(prebuilt_offnx TRUE)
elseif(name STREQUAL "libtranslate_jni.so")
    set(prebuilt_offnx TRUE)
    set(prebuilt_mlkit TRUE)
endif()
execute_process(COMMAND "${NM}" -D --undefined-only "${LIB}" OUTPUT_VARIABLE imports COMMAND_ERROR_IS_FATAL ANY)
set(forbidden execlp execve system)
if(NOT prebuilt_mlkit)
    list(APPEND forbidden fork)
endif()
if(NOT prebuilt_offnx)
    list(APPEND forbidden prctl dlopen)
endif()
foreach(name ${forbidden})
    if(imports MATCHES " U ${name}(@|\n)")
        message(FATAL_ERROR "${LIB} imports ${name}")
    endif()
endforeach()
if(prebuilt_offnx)
    return()
endif()
execute_process(COMMAND "${NM}" -D --defined-only "${LIB}" OUTPUT_VARIABLE exports COMMAND_ERROR_IS_FATAL ANY)
string(REGEX REPLACE "\n$" "" exports "${exports}")
string(REPLACE "\n" ";" exports "${exports}")
foreach(line IN LISTS exports)
    if(NOT line MATCHES " (Java_[A-Za-z0-9_]+|JNI_OnLoad|JNI_OnUnload)(@|$)")
        message(FATAL_ERROR "${LIB} exports more than JNI entry points: ${line}")
    endif()
endforeach()
