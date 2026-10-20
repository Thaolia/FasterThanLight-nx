// stb_image implementation unit (PNG only). The declarations are included by the inline natives of
// com.pocketwormhole.nx.NativePngImageData; the header itself lives in third_party/stb.
#define STB_IMAGE_IMPLEMENTATION
#define STBI_ONLY_PNG
#define STBI_NO_STDIO
#include "stb/stb_image.h"
