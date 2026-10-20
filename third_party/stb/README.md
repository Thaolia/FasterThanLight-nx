# stb_image

`stb_image.h` v2.30 from https://github.com/nothings/stb (public domain / MIT, see the end of the
header), unmodified. Only the PNG decoder is compiled (`STBI_ONLY_PNG`, `STBI_NO_STDIO`) in
`switch/src/main/cpp/stb_image_impl.cpp`; `com.pocketwormhole.nx.NativePngImageData` calls it
through Clearwing inline natives. The transpile step copies this directory to
`<buildRoot>/WormholeNX/src/native/stb`.
