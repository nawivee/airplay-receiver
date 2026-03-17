cmake_minimum_required(VERSION 3.22)
project(aircast_receiver)

# ---------------------------------------------------------------------------
# Collect UxPlay lib/ sources — exclude dnssd.c (needs dns_sd.h / avahi,
# not available on Android; we provide android_dnssd.c instead)
# ---------------------------------------------------------------------------
file(GLOB UXPLAY_LIB_SRCS   "UxPlay/lib/*.c")
file(GLOB LLHTTP_SRCS        "UxPlay/lib/llhttp/*.c")
file(GLOB PLAYFAIR_SRCS      "UxPlay/lib/playfair/*.c")

list(FILTER UXPLAY_LIB_SRCS EXCLUDE REGEX ".*dnssd\\.c$")

# ---------------------------------------------------------------------------
# libplist — fetched at configure time
# Provides: plist-2.0 (static)
# ---------------------------------------------------------------------------
include(FetchContent)
FetchContent_Declare(
    libplist
    GIT_REPOSITORY https://github.com/libimobiledevice/libplist.git
    GIT_TAG        2.3.0
    GIT_SHALLOW    TRUE
)
FetchContent_Populate(libplist)

# libplist 2.3.0 is autotools-only — build it manually from source
add_library(plist-2.0 STATIC
    ${libplist_SOURCE_DIR}/src/plist.c
    ${libplist_SOURCE_DIR}/src/bplist.c
    ${libplist_SOURCE_DIR}/src/xplist.c
    ${libplist_SOURCE_DIR}/src/jplist.c
    ${libplist_SOURCE_DIR}/src/jsmn.c
    ${libplist_SOURCE_DIR}/src/oplist.c
    ${libplist_SOURCE_DIR}/src/out-default.c
    ${libplist_SOURCE_DIR}/src/out-limd.c
    ${libplist_SOURCE_DIR}/src/out-plutil.c
    ${libplist_SOURCE_DIR}/src/base64.c
    ${libplist_SOURCE_DIR}/src/bytearray.c
    ${libplist_SOURCE_DIR}/src/hashtable.c
    ${libplist_SOURCE_DIR}/src/ptrarray.c
    ${libplist_SOURCE_DIR}/src/time64.c
    ${libplist_SOURCE_DIR}/libcnary/cnary.c
    ${libplist_SOURCE_DIR}/libcnary/node.c
    ${libplist_SOURCE_DIR}/libcnary/node_list.c
)
target_include_directories(plist-2.0 PUBLIC
    ${libplist_SOURCE_DIR}/include
    ${libplist_SOURCE_DIR}/src
    ${libplist_SOURCE_DIR}/libcnary/include
)
target_compile_definitions(plist-2.0 PRIVATE HAVE_STRNDUP=1)

# ---------------------------------------------------------------------------
# OpenSSL — built from source (cloned into openssl-cmake/)
# ---------------------------------------------------------------------------
set(WITH_APPS  OFF CACHE BOOL "" FORCE)
set(WITH_TESTS OFF CACHE BOOL "" FORCE)
add_subdirectory(openssl-cmake)

# ---------------------------------------------------------------------------
# aircast shared library
# ---------------------------------------------------------------------------
add_library(aircast SHARED
    ${UXPLAY_LIB_SRCS}
    ${LLHTTP_SRCS}
    ${PLAYFAIR_SRCS}
    android_dnssd.c
    airplay_jni.cpp
)

target_include_directories(aircast PRIVATE
    UxPlay/lib
    UxPlay/lib/llhttp
    UxPlay/lib/playfair
    openssl-cmake/include               # OpenSSL headers
    ${CMAKE_CURRENT_BINARY_DIR}/openssl-cmake  # generated opensslconf.h
)

target_compile_definitions(aircast PRIVATE
    ANDROID
    SUPPRESS_AVAHI_COMPAT_WARNING
    NO_MARCH_NATIVE
    NOHOLD
    OPENSSL_API_COMPAT=0x10101000L
    PLIST_230   # libplist >= 2.3.0: use plist_mem_free instead of plist_to_xml_free
)

target_compile_options(aircast PRIVATE
    -O2
    -fPIC
    -D_REENTRANT
    -D_LARGEFILE64_SOURCE
    -D_FILE_OFFSET_BITS=64
    -Wall
)

target_link_libraries(aircast
    plist-2.0           # from FetchContent libplist
    crypto              # from FetchContent openssl-cmake
    android             # ANativeWindow, etc.
    log                 # __android_log_print
    mediandk            # AMediaCodec
)
