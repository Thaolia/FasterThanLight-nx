#!/usr/bin/env python3
"""Post-link workaround for Ryujinx's JIT: neutralise the GCS / SME instructions of libgcc.

GCC 16's libgcc unwinder reads the Guarded Control Stack pointer and pops the GCS behind a
`chkfeat x16` guard, and `__arm_za_disable` touches the SME state (TPIDR2_EL0, SMSTOP) behind the
`__aarch64_have_sme` flag. None of it executes on a Switch (ARMv8.0: no FEAT_GCS, no SME), but
Ryujinx (ARMeilleure) translates whole functions ahead of execution and aborts on the unknown
system registers ("Unknown MRS 0xD53B2521", "Unknown MRS 0xD53BD0AE") the first time a C++
exception unwinds, which the Clearwing runtime and openal-soft do in routine paths. Each
instruction is rewritten to an equivalent for the "feature absent" path: dead code on hardware,
translatable under the emulator.
"""
import sys

NOP = 0xD503201F
PATCHES = {
    0xD53B2521: 0xD2800001,  # mrs x1, gcspr_el0   -> mov x1, #0   (_Unwind_*_Phase2)
    0xD52B773F: NOP,         # gcspopm                               (_Unwind_RaiseException/Resume)
    0xD53BD0AE: 0xD280000E,  # mrs x14, tpidr2_el0 -> mov x14, #0  (__arm_za_disable, __arm_tpidr2_save)
    0xD51BD0BF: NOP,         # msr tpidr2_el0, xzr                   (__arm_za_disable)
    0xD503447F: NOP,         # smstop za                             (__arm_za_disable)
    0xD503467F: NOP,         # smstop
}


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
    counts = {}
    for old, new in PATCHES.items():
        pattern = old.to_bytes(4, "little")
        replacement = new.to_bytes(4, "little")
        pos = data.find(pattern)
        while pos != -1:
            if pos % 4 == 0:
                data[pos:pos + 4] = replacement
                counts[old] = counts.get(old, 0) + 1
            pos = data.find(pattern, pos + 1)
    if counts:
        with open(path, "wb") as f:
            f.write(data)
    summary = ", ".join(f"{old:08x}x{n}" for old, n in counts.items()) or "nothing"
    print(f"patch_ryujinx_mrs: rewrote {summary} in {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
