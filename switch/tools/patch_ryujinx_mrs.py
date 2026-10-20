#!/usr/bin/env python3
"""Post-link workaround for Ryujinx's JIT: rewrite `mrs x1, gcspr_el0` (0xD53B2521) as `mov x1, #0`.

GCC 16's libgcc unwinder (_Unwind_RaiseException_Phase2 / _Unwind_ForcedUnwind_Phase2) reads the
Guarded Control Stack pointer behind a `chkfeat x16` guard, so the instruction never executes on a
Switch (ARMv8.0, no FEAT_GCS). Ryujinx (ARMeilleure) translates whole functions ahead of execution
and aborts on the unknown system register with "Unknown MRS 0xD53B2521" the first time a C++
exception unwinds (the Clearwing runtime and openal-soft both throw in routine paths). The
replacement is dead code on hardware and harmless under the emulator.
"""
import sys

MRS_X1_GCSPR_EL0 = (0xD53B2521).to_bytes(4, "little")
MOV_X1_0 = (0xD2800001).to_bytes(4, "little")


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: patch_ryujinx_mrs.py <elf>", file=sys.stderr)
        return 2
    path = sys.argv[1]
    with open(path, "rb") as f:
        data = bytearray(f.read())
    if data[:4] != b"\x7fELF":
        print(f"{path}: not an ELF file", file=sys.stderr)
        return 1
    count = 0
    pos = data.find(MRS_X1_GCSPR_EL0)
    while pos != -1:
        if pos % 4 == 0:
            data[pos:pos + 4] = MOV_X1_0
            count += 1
        pos = data.find(MRS_X1_GCSPR_EL0, pos + 1)
    if count:
        with open(path, "wb") as f:
            f.write(data)
    print(f"patch_ryujinx_mrs: {count} gcspr_el0 read(s) rewritten in {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
