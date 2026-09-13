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
# libplist — use local copy (FetchContent has network issues)
# Provides: plist-2.0 (static)
# ---------------------------------------------------------------------------
set(LIBPLIST_SOURCE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/libplist-local)

# libplist 2.3.0 is autotools-only — build it manually from source
add_library(plist-2.0 STATIC
    ${LIBPLIST_SOURCE_DIR}/src/plist.c
    ${LIBPLIST_SOURCE_DIR}/src/bplist.c
    ${LIBPLIST_SOURCE_DIR}/src/xplist.c
    ${LIBPLIST_SOURCE_DIR}/src/jplist.c
    ${LIBPLIST_SOURCE_DIR}/src/jsmn.c
    ${LIBPLIST_SOURCE_DIR}/src/oplist.c
    ${LIBPLIST_SOURCE_DIR}/src/out-default.c
    ${LIBPLIST_SOURCE_DIR}/src/out-limd.c
    ${LIBPLIST_SOURCE_DIR}/src/out-plutil.c
    ${LIBPLIST_SOURCE_DIR}/src/base64.c
    ${LIBPLIST_SOURCE_DIR}/src/bytearray.c
    ${LIBPLIST_SOURCE_DIR}/src/hashtable.c
    ${LIBPLIST_SOURCE_DIR}/src/ptrarray.c
    ${LIBPLIST_SOURCE_DIR}/src/time64.c
    ${LIBPLIST_SOURCE_DIR}/libcnary/cnary.c
    ${LIBPLIST_SOURCE_DIR}/libcnary/node.c
    ${LIBPLIST_SOURCE_DIR}/libcnary/node_list.c
)
target_include_directories(plist-2.0 PUBLIC
    ${LIBPLIST_SOURCE_DIR}/include
    ${LIBPLIST_SOURCE_DIR}/src
    ${LIBPLIST_SOURCE_DIR}/libcnary/include
)
target_compile_definitions(plist-2.0 PRIVATE HAVE_STRNDUP=1)

# ---------------------------------------------------------------------------
# OpenSSL — pre-built static libs (KDAB android_openssl)
# ---------------------------------------------------------------------------
set(OPENSSL_ABI_DIR ${CMAKE_CURRENT_SOURCE_DIR}/openssl-cmake/ssl_1.1/${CMAKE_ANDROID_ARCH_ABI})

add_library(crypto STATIC IMPORTED)
set_target_properties(crypto PROPERTIES
    IMPORTED_LOCATION ${OPENSSL_ABI_DIR}/libcrypto.a
)

add_library(ssl STATIC IMPORTED)
set_target_properties(ssl PROPERTIES
    IMPORTED_LOCATION ${OPENSSL_ABI_DIR}/libssl.a
)

target_include_directories(crypto INTERFACE ${OPENSSL_ABI_DIR}/include)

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
    plist-2.0           # local libplist
    ${OPENSSL_ABI_DIR}/libcrypto.a   # OpenSSL crypto (static)
    ${OPENSSL_ABI_DIR}/libssl.a      # OpenSSL ssl (static)
    android             # ANativeWindow, etc.
    log                 # __android_log_print
    mediandk            # AMediaCodec
)
