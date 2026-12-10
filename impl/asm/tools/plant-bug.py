#!/usr/bin/env python3
"""Builds the assembly with a bug planted, to check that the tests and the fuzzer find it (see AGENTS.md, Fuzzing).

Usage: tools/plant-bug.py [name ...]   (no name: all)
Writes target/planted/<name>.so; run the tests or the fuzzer on one with -Djsonfilter.asm.library=<path> or LIBRARY=<path>.
"""
import os, subprocess, sys

M = {
  # skipObjectMaxStringLength: a long value followed directly by the next token is no longer truncated at the boundary
  'fs': ('''.Lfs_value:                             /* ecx = next offset */
	mov	eax, dword ptr [FP + FR_SE]
	sub	eax, rO
	cmp	eax, dword ptr [FP + FR_MSL2]
	jl	4f''', '''.Lfs_value:                             /* ecx = next offset */
	mov	eax, dword ptr [FP + FR_SE]
	sub	eax, rO
	cmp	eax, dword ptr [FP + FR_MSL2]
	jle	4f'''),
  # anonymizeObjectOrArray: nested brackets are not counted
  'fa': ('''.Lfa_open:
	inc	rBL
.Lfa_next:''', '''.Lfa_open:
	nop
.Lfa_next:'''),
  # a quote found in the cached mask skips the backslash check
  'q_cache': ('''	jc	.Lsq_vector                 /* none at or after eax within them */
	add	eax, edx
	jmp	.Lsq_check''', '''	jc	.Lsq_vector                 /* none at or after eax within them */
	add	eax, edx
	jmp	.Lsq_ret'''),
  # opening and closing brackets swapped in the max size skip loop
  'class_parity': ('''	test	ecx, 1                      /* ']' and '}' are odd */
	jnz	3f''', '''	test	ecx, 1                      /* ']' and '}' are odd */
	jz	3f'''),
  # off by one after a whitespace run in the skip loops
  'ws_run': ('''call .Lskipws; pop rdi; mov edx, dword ptr [FP + FR_N]; dec eax''', '''call .Lskipws; pop rdi; mov edx, dword ptr [FP + FR_N]'''),
  # reads up to 16 bytes past the end of the array, in the 32-byte loop of scanq
  'oob_vector': ('''.Lsq_32:                                /* near the end of the array: 32 bytes at a time, then one at a time */
	add	ecx, 32''', '''.Lsq_32:                                /* near the end of the array: 32 bytes at a time, then one at a time */
	add	ecx, 48'''),
  # skipws one byte at a time without the bounds check
  'oob_tail': ('''3:	cmp	eax, edx
	jae	.Lfallback
	cmp	byte ptr [BASE + rax], 0x20
	jg	4f
	inc	eax
	jmp	3b''', '''3:	cmp	byte ptr [BASE + rax], 0x20
	jg	4f
	inc	eax
	jmp	3b'''),
  # skipws does not advance past 32 bytes of whitespace: an endless loop
  'hang': ('''	jnz	2f
	add	eax, 32
	jmp	1b''', '''	jnz	2f
	add	eax, 0
	jmp	1b'''),
  # the check for escapes in keys, which leaves them to Java when any-path names might match, skips the first byte
  'enc_any': ('''	xor	esi, esi
5:	cmp	esi, eax
	jge	.Lam_none''', '''	mov	esi, 1
5:	cmp	esi, eax
	jge	.Lam_none'''),
  # truncation splits an escaped surrogate pair
  'surrogate': ('''.Lal_surrogate:
	/* do not split an escaped surrogate pair */
	cmp	eax, 6
	jle	.Lal_ret''', '''.Lal_surrogate:
	/* do not split an escaped surrogate pair */
	cmp	eax, 6
	jmp	.Lal_ret'''),
  # in an anonymized subtree, a scalar whose message would end exactly at the max size limit is taken not to fit
  'an_scalar': ('''	add	edx, dword ptr [rsi + CFG_ANONLEN]
	cmp	edx, rL
	jle	1f
	mov	rL, rO
	jmp	.Lpm_check
1:	SMUPD''', '''	add	edx, dword ptr [rsi + CFG_ANONLEN]
	cmp	edx, rL
	jl	1f
	mov	rL, rO
	jmp	.Lpm_check
1:	SMUPD'''),
  # the same, for the value of a key in an anonymized object
  'an_value': ('''	add	edx, dword ptr [rsi + CFG_ANONLEN]
	cmp	edx, rL
	jle	8f''', '''	add	edx, dword ptr [rsi + CFG_ANONLEN]
	cmp	edx, rL
	jl	8f'''),
  # the check for escapes in keys longer than a path name, which leaves them to Java, skips the first byte
  'mp_enc': ('''	je	.Lmp_skip
	xor	eax, eax
1:	cmp	eax, edx''', '''	je	.Lmp_skip
	mov	eax, 1
1:	cmp	eax, edx'''),
}


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    source = open(os.path.join(here, '..', 'src', 'main', 'asm', 'jsonlogfilter.S')).read()
    names = sys.argv[1:] or sorted(M)
    target = os.path.join(here, '..', 'target', 'planted')
    os.makedirs(target, exist_ok=True)
    for name in names:
        old, new = M[name]
        if source.count(old) != 1:
            sys.exit('%s: the code it changes is not found once in the source' % name)
        path = os.path.join(target, name)
        with open(path + '.S', 'w') as f:
            f.write(source.replace(old, new))
        subprocess.run(['gcc', '-shared', '-nostdlib', '-Wl,-z,noexecstack', '-Wl,--build-id=none', '-o', path + '.so', path + '.S'], check=True)
        print(os.path.normpath(path + '.so'))


if __name__ == '__main__':
    main()
