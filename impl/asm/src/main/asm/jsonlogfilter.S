/*
 * x86-64 (System V, AVX2 + BMI1) implementation of the max size pass of
 * PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter for byte[] (UTF-8) input,
 * i.e. PathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter.processMaxSize(byte[], ..)
 * together with the helpers it calls:
 *
 *  - ByteArrayWhitespaceSizeFilter.skipObjectOrArrayMaxSizeMaxStringLength(..)
 *  - ByteArrayWhitespaceSizeFilter.anonymizeObjectOrArrayMaxSize(..)
 *  - ByteArrayWhitespaceFilter.addMaxLength(..) and skipWhitespace(..)
 *  - ByteArrayRangesFilter.scanQuotedValue(..), scanBeyondUnquotedValue(..), skipObjectOrArray(..),
 *    getStringAlignment(..)
 *  - MaxSizeJsonFilter.markToLimit(..), closeStructure(..), hasContent(..)
 *  - PathItem.constrain(..) / matchPath(..) and AnyPathFilters.matchPath(..) over tables built in Java
 *
 * The code follows the Java control flow statement by statement, so that the output is identical, except for
 * shortcuts which give the same results:
 *  - scanQuotedValue (.Lscanq) keeps the quotes of the last 64 bytes compared, and finds the next quote in them;
 *  - the skip loops step over a run of bytes <= 0x20 at once (those bytes do nothing there), and tell the bytes
 *    apart with a table.
 * All index arithmetic is done on 32-bit registers with signed comparisons, like Java ints.
 *
 * Contract: either the output is exactly what the Java code produces, or the function returns
 * STATUS_FALLBACK (-1) and the caller runs the Java code instead. Java throws (and the filter returns false)
 * on reads outside the array; here every such read returns STATUS_FALLBACK, so that the Java code can
 * reproduce the exception. Rare cases are also left to Java: keys with escapes which might match a path,
 * nesting deeper than MAXDEPTH, and max path matches running out.
 *
 * Writes are checked against the output capacity; STATUS_NEED_CAPACITY (-2) asks the caller to grow the
 * buffer and call again.
 *
 * int32 jlf_process_max_size(const config *cfg, const int8 *chars, int64 charsLength,
 *                            int8 *out, int64 outCapacity, int32 *state)
 */

#define ABI_VERSION 2

#define STATUS_FALLBACK      -1
#define STATUS_NEED_CAPACITY -2

/* state (int32[16]), see AsmPathMaxStringLengthMaxSizeRemoveWhitespaceJsonFilter */
#define ST_OFFSET   0
#define ST_R        4
#define ST_L        8
#define ST_F        12
#define ST_M        16
#define ST_SM       20
#define ST_BL       24
#define ST_LV       28
#define ST_PM       32
#define ST_OS       36
#define ST_PRUNES   40
#define ST_ANONS    44
#define ST_MSLC     48
#define ST_RESULT   52

/* config, see NativeConfig */
#define CFG_MSL2      0
#define CFG_ANYN      4
#define CFG_PRUNE     8
#define CFG_PRUNELEN  16
#define CFG_ANONLEN   20
#define CFG_ANON      24
#define CFG_TRUNC     32
#define CFG_TRUNCLEN  40
#define CFG_ANYENC    44
#define CFG_ROOT      48
#define CFG_ANY       56
#define CFG_FIRST     64

/* path node */
#define PN_TYPE    0
#define PN_LEVEL   4
#define PN_PARENT  8
#define PN_NEXT    16
#define PN_KEYS    24
#define PN_COUNT   32
#define PN_FTYPE   36

/* path node key entry */
#define KE_PTR   0
#define KE_LEN   8
#define KE_NEXT  16
#define KE_SIZE  24

/* any path entry */
#define AE_PTR   0
#define AE_LEN   8
#define AE_TYPE  12
#define AE_SIZE  16

#define T_SINGLE    1
#define T_MULTI     2
#define T_STAR      3
#define T_STARMULTI 4
#define T_END       5

#define FT_ANON   1
#define FT_PRUNE  2

/* stack frame, addressed via FP so that it is reachable from internal subroutines */
#define FR_N       0
#define FR_R       4
#define FR_CAP     8
#define FR_PM      12
#define FR_PRUNES  16
#define FR_ANONS   20
#define FR_MSLC    24
#define FR_LV      28
#define FR_CFG     32
#define FR_STATE   40
#define FR_P       48
#define FR_PREV    56
#define FR_E       64
#define FR_N1      68
#define FR_WS      72
#define FR_FT      76
#define FR_MSL2    80
#define FR_LLIM    84
#define FR_KEPT    88
#define FR_ANYN    92
#define FR_AM_F    96
#define FR_AM_E    100
#define FR_AM_AL   104
#define FR_AM_RM   108
#define FR_AM_RES  112
#define FR_SE      116
#define FR_SN1     120
#define FR_SWS     124
#define FR_MPNODE  128
#define FR_MPCNT   136
#define FR_MPBS    140
#define FR_AMCNT   144
#define FR_SKOPEN  148
#define FR_SKCLOSE 152
#define FR_DIG     160
#define FR_QMASK   176   /* the quotes of the 64 bytes from FR_QBASE, for .Lscanq */
#define FR_QBASE   184
#define FR_BR      192
#define MAXDEPTH   1024
#define FRAME      (FR_BR + MAXDEPTH)

/* byte classes in the skip loops (.Lskipclass); brackets: opening even, closing = opening + 1 */
#define SC_QUOTE     1
#define SC_LBRACKET  2
#define SC_RBRACKET  3
#define SC_LBRACE    4
#define SC_RBRACE    5
#define SC_TN        6
#define SC_F         7
#define SC_WS        8

/* characters */
#define CH_TAB       0x09
#define CH_LF        0x0A
#define CH_CR        0x0D
#define CH_SPACE     0x20
#define CH_QUOTE     0x22
#define CH_COMMA     0x2C
#define CH_COLON     0x3A
#define CH_LBRACKET  0x5B
#define CH_BACKSLASH 0x5C
#define CH_RBRACKET  0x5D
#define CH_LBRACE    0x7B
#define CH_RBRACE    0x7D
#define CH_D_UPPER   0x44
#define CH_D_LOWER   0x64
#define CH_F         0x66
#define CH_N         0x6E
#define CH_T         0x74
#define CH_U         0x75

/*
 * Registers, kept across the whole function. All indexes are Java ints in 32-bit registers.
 * Internal subroutines may clobber rax, rcx, rdx, rsi, rdi and ymm0-ymm3.
 */
#define BASE  r15   /* chars */
#define OUTB  r14   /* output buffer */
#define rO    r13d  /* offset */
#define qO    r13
#define rL    r12d  /* maxSizeLimit */
#define rF    ebx   /* flushOffset */
#define qF    rbx
#define rM    ebp   /* mark */
#define qM    rbp
#define rOS   r11d  /* output size */
#define qOS   r11
#define rSM   r10d  /* streamMark */
#define rBL   r9d   /* bracketLevel */
#define qBL   r9
#define FP    r8    /* frame */
/* ymm15: 0x20 in every byte, ymm14: '"' in every byte */

/* bounds check of an index (also catches negative indexes) */
#define CHK(idx) cmp idx, dword ptr [FP + FR_N]; jae .Lfallback
/* checked load of a signed byte */
#define LDBS(dst, idx, idxq) cmp idx, dword ptr [FP + FR_N]; jae .Lfallback; movsx dst, byte ptr [BASE + idxq]
/* in the skip loops (edi = level, edx = length): a run of bytes <= 0x20 from eax, which the Java loops step over
   one at a time, with the vector scan; eax is left before the next byte */
#define SKIPWS_RUN push rdi; mov esi, eax; call .Lskipws; pop rdi; mov edx, dword ptr [FP + FR_N]; dec eax
/* if(flushOffset <= mark) streamMark = stream.size() + mark - flushOffset; */
#define SMUPD cmp rF, rM; jg 9f; lea rSM, [qOS + qM]; sub rSM, rF; 9:
/* squareBrackets[bracketLevel++] = val */
#define PUSHBR(val8) cmp rBL, MAXDEPTH; jae .Lfallback; mov byte ptr [FP + qBL + FR_BR], val8; inc rBL

	.intel_syntax noprefix
	.text

	.globl	jlf_abi_version
	.type	jlf_abi_version, @function
jlf_abi_version:
	mov	eax, ABI_VERSION
	ret
	.size	jlf_abi_version, .-jlf_abi_version

/* int32 jlf_cpu_supported(): 1 if AVX2 and BMI1 are available and enabled by the OS */
	.globl	jlf_cpu_supported
	.type	jlf_cpu_supported, @function
jlf_cpu_supported:
	push	rbx
	mov	eax, 1
	xor	ecx, ecx
	cpuid
	and	ecx, 0x18000000            /* OSXSAVE (27) and AVX (28) */
	cmp	ecx, 0x18000000
	jne	1f
	xor	ecx, ecx
	xgetbv
	and	eax, 6                     /* XMM and YMM state */
	cmp	eax, 6
	jne	1f
	mov	eax, 7
	xor	ecx, ecx
	cpuid
	and	ebx, 0x28                  /* BMI1 (3) and AVX2 (5) */
	cmp	ebx, 0x28
	jne	1f
	mov	eax, 1
	pop	rbx
	ret
1:	xor	eax, eax
	pop	rbx
	ret
	.size	jlf_cpu_supported, .-jlf_cpu_supported

	.globl	jlf_process_max_size
	.type	jlf_process_max_size, @function
	.p2align 5
jlf_process_max_size:
	push	rbx
	push	rbp
	push	r12
	push	r13
	push	r14
	push	r15
	sub	rsp, FRAME
	mov	eax, r8d                    /* output capacity */
	mov	FP, rsp
	mov	dword ptr [FP + FR_QBASE], 0x80000000  /* no quotes compared yet */
	mov	dword ptr [FP + FR_CAP], eax
	mov	qword ptr [FP + FR_STATE], r9
	mov	qword ptr [FP + FR_CFG], rdi
	mov	dword ptr [FP + FR_N], edx
	mov	BASE, rsi
	mov	OUTB, rcx

	mov	eax, 0x20202020
	vmovd	xmm15, eax
	vpbroadcastd ymm15, xmm15
	mov	eax, 0x22222222
	vmovd	xmm14, eax
	vpbroadcastd ymm14, xmm14

	mov	eax, dword ptr [rdi + CFG_MSL2]
	mov	dword ptr [FP + FR_MSL2], eax
	mov	eax, dword ptr [rdi + CFG_ANYN]
	mov	dword ptr [FP + FR_ANYN], eax
	mov	rax, qword ptr [rdi + CFG_ROOT]
	mov	qword ptr [FP + FR_P], rax

	mov	rsi, r9
	mov	rO, dword ptr [rsi + ST_OFFSET]
	mov	eax, dword ptr [rsi + ST_R]
	mov	dword ptr [FP + FR_R], eax
	mov	rL, dword ptr [rsi + ST_L]
	mov	rF, dword ptr [rsi + ST_F]
	mov	rM, dword ptr [rsi + ST_M]
	mov	rSM, dword ptr [rsi + ST_SM]
	mov	eax, dword ptr [rsi + ST_LV]
	mov	dword ptr [FP + FR_LV], eax
	mov	eax, dword ptr [rsi + ST_PM]
	mov	dword ptr [FP + FR_PM], eax
	mov	rOS, dword ptr [rsi + ST_OS]
	mov	rBL, dword ptr [rsi + ST_BL]
	xor	eax, eax
	mov	dword ptr [FP + FR_PRUNES], eax
	mov	dword ptr [FP + FR_ANONS], eax
	mov	dword ptr [FP + FR_MSLC], eax
	test	rBL, rBL                    /* the bracket stack starts empty */
	jnz	.Lfallback
	cmp	rOS, dword ptr [FP + FR_CAP]
	ja	.Lfallback

/* ------------------------------------------------------------------------------------------------ */
/* main loop: processMaxSize(..)                                                                    */
/* ------------------------------------------------------------------------------------------------ */
	.p2align 4
.Lloop:
	cmp	rO, rL
	jge	.Lafter
	CHK(rO)
	movsx	eax, byte ptr [BASE + qO]
	cmp	eax, 0x20
	jg	.Lm_dispatch
	SMUPD
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	sub	rL, rO
	mov	esi, rO
	call	.Lskipws
	mov	rO, eax
	add	rL, eax
	mov	rF, eax
	movsx	eax, byte ptr [BASE + qO]
.Lm_dispatch:
	cmp	eax, CH_QUOTE
	je	.Lm_quote
	cmp	eax, CH_COMMA
	je	.Lm_comma
	cmp	eax, CH_RBRACE
	je	.Lm_rbrace
	cmp	eax, CH_LBRACE
	je	.Lm_lbrace
	cmp	eax, CH_RBRACKET
	je	.Lm_rbracket
	cmp	eax, CH_LBRACKET
	je	.Lm_lbracket
	inc	rO
	jmp	.Lloop

.Lm_comma:
	mov	rM, rO
	inc	rO
	jmp	.Lloop

.Lm_lbrace:
	dec	rL
	cmp	rO, rL
	jge	.Lafter
	inc	rO
	xor	edx, edx
	PUSHBR(dl)
	mov	rM, rO
	inc	dword ptr [FP + FR_LV]
	jmp	.Lloop

.Lm_rbrace:
	dec	dword ptr [FP + FR_LV]
	dec	rBL
	inc	rL
	inc	rO
	mov	rM, rO
	test	rBL, rBL
	jz	.Lafter
	jmp	.Lloop

.Lm_lbracket:
	dec	rL
	cmp	rO, rL
	jge	.Lafter
	mov	dl, 1
	PUSHBR(dl)
	inc	rO
	mov	rM, rO
	jmp	.Lloop

.Lm_rbracket:
	dec	rBL
	inc	rL
	inc	rO
	mov	rM, rO
	test	rBL, rBL
	jz	.Lafter
	jmp	.Lloop

.Lm_quote:
	mov	esi, rO
	call	.Lscanq                     /* eax = endQuoteIndex */
	mov	dword ptr [FP + FR_E], eax
	lea	ecx, [rax + 1]              /* nextOffset */
	SMUPD
	CHK(ecx)
	movsx	edx, byte ptr [BASE + rcx]
	cmp	edx, CH_COLON
	je	.Lm_key
	mov	dword ptr [FP + FR_WS], 0
	cmp	edx, 0x20
	jg	.Lm_value
	mov	esi, ecx
	call	.Lskipws
	mov	ecx, eax
	mov	edx, eax
	sub	edx, dword ptr [FP + FR_E]
	dec	edx                         /* whitespace = nextOffset - endQuoteIndex - 1 */
	mov	dword ptr [FP + FR_WS], edx
	cmp	byte ptr [BASE + rcx], CH_COLON
	jne	.Lm_value
	add	rL, edx
	jmp	.Lm_key

.Lm_value:
	mov	dword ptr [FP + FR_N1], ecx
	mov	eax, dword ptr [FP + FR_E]
	sub	eax, rO
	cmp	eax, dword ptr [FP + FR_MSL2]
	jge	.Lm_value_long
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_E]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	jmp	.Lm_value_written
.Lm_value_long:
	mov	esi, rO
	mov	edx, rF
	mov	ecx, dword ptr [FP + FR_E]
	call	.Laddmaxlen
	add	rL, eax
.Lm_value_written:
	cmp	dword ptr [FP + FR_E], rL
	jl	1f
	/* the value does not fit: remove it, and cut the document at the mark */
	mov	rOS, rSM
	mov	rF, rM
	mov	rO, rM
	jmp	.Lafter
1:	add	rL, dword ptr [FP + FR_WS]
	mov	ecx, dword ptr [FP + FR_N1]
	mov	rF, ecx
	mov	rO, ecx
	jmp	.Lloop

.Lm_key:                                /* ecx = index of ':' */
	mov	dword ptr [FP + FR_N1], ecx
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_E]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	mov	al, CH_COLON
	call	.Lwrite_byte
	inc	dword ptr [FP + FR_N1]

	/* previousPathItem = pathItem.constrain(level) */
	mov	rsi, qword ptr [FP + FR_P]
	mov	edx, dword ptr [FP + FR_LV]
	call	.Lconstrain
	mov	qword ptr [FP + FR_PREV], rax
	/* pathItem = previousPathItem.matchPath(level, chars, offset + 1, endQuoteIndex) */
	mov	rsi, rax
	mov	edx, dword ptr [FP + FR_LV]
	lea	ecx, [qO + 1]
	mov	edi, dword ptr [FP + FR_E]
	call	.Lmatchpath
	xor	ecx, ecx
	cmp	dword ptr [rax + PN_TYPE], T_END
	jne	1f
	mov	ecx, dword ptr [rax + PN_FTYPE]
	mov	dword ptr [FP + FR_FT], ecx
	mov	rsi, rax
	mov	edx, dword ptr [FP + FR_LV]
	call	.Lconstrain
	mov	ecx, dword ptr [FP + FR_FT]
1:	mov	qword ptr [FP + FR_P], rax
	mov	dword ptr [FP + FR_FT], ecx
	cmp	dword ptr [FP + FR_ANYN], 0
	je	2f
	cmp	ecx, FT_PRUNE
	je	2f
	lea	ecx, [qO + 1]
	mov	edi, dword ptr [FP + FR_E]
	call	.Lanymatch
	cmp	eax, dword ptr [FP + FR_FT]  /* strongest */
	jle	2f
	mov	dword ptr [FP + FR_FT], eax
2:	mov	ecx, dword ptr [FP + FR_N1]
	CHK(ecx)
	cmp	byte ptr [BASE + rcx], 0x20
	jg	3f
	mov	rO, ecx
	mov	esi, ecx
	call	.Lskipws
	mov	ecx, eax
	mov	dword ptr [FP + FR_N1], ecx
	add	rL, ecx
	sub	rL, rO
3:	mov	rF, ecx
	mov	eax, dword ptr [FP + FR_FT]
	test	eax, eax
	jnz	.Lm_filtered

	cmp	dword ptr [FP + FR_ANYN], 0
	jne	.Lm_continue_n1
	mov	rax, qword ptr [FP + FR_PREV]
	mov	edx, dword ptr [rax + PN_LEVEL]
	mov	rax, qword ptr [FP + FR_P]
	cmp	edx, dword ptr [rax + PN_LEVEL]
	jl	.Lm_continue_n1
	/* skip here */
	movsx	eax, byte ptr [BASE + rcx]
	cmp	eax, CH_LBRACE
	je	.Lm_skip_struct
	cmp	eax, CH_LBRACKET
	je	.Lm_skip_struct
	cmp	eax, CH_QUOTE
	je	.Lm_continue_n1
	mov	rF, ecx
	mov	esi, ecx
	call	.Lscan_unq
	mov	rO, eax
	jmp	.Lloop
.Lm_continue_n1:
	mov	rO, ecx
	jmp	.Lloop
.Lm_skip_struct:
	dec	rL
	cmp	ecx, rL
	jl	1f
	mov	rO, ecx
	jmp	.Lafter
1:	cmp	eax, CH_LBRACKET
	sete	dl
	PUSHBR(dl)
	lea	rM, [rcx + 1]
	lea	rO, [rcx + 1]
	jmp	.Lsk_entry

.Lm_filtered:                           /* eax = filter type, ecx = nextOffset */
	cmp	eax, FT_PRUNE
	jne	.Lm_anon
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, ecx
	add	edx, dword ptr [rsi + CFG_PRUNELEN]
	cmp	edx, rL
	jle	1f
	mov	rO, ecx
	jmp	.Lafter
1:	movsx	eax, byte ptr [BASE + rcx]
	mov	esi, ecx
	cmp	eax, CH_LBRACKET
	je	2f
	cmp	eax, CH_LBRACE
	je	2f
	cmp	eax, CH_QUOTE
	je	3f
	call	.Lscan_unq
	jmp	4f
2:	call	.Lskip_oa
	jmp	4f
3:	call	.Lscanq
	inc	eax
4:	mov	rO, eax
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, dword ptr [rsi + CFG_PRUNELEN]
	mov	rsi, qword ptr [rsi + CFG_PRUNE]
	call	.Lwrite_mem
	inc	dword ptr [FP + FR_PRUNES]
	add	rL, rO
	sub	rL, dword ptr [FP + FR_N1]
	mov	rsi, qword ptr [FP + FR_CFG]
	sub	rL, dword ptr [rsi + CFG_PRUNELEN]
	mov	rM, rO
	mov	rF, rO
	jmp	.Lpm_check

.Lm_anon:
	movsx	eax, byte ptr [BASE + rcx]
	cmp	eax, CH_LBRACKET
	je	.Lm_anon_struct
	cmp	eax, CH_LBRACE
	je	.Lm_anon_struct
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, ecx
	add	edx, dword ptr [rsi + CFG_ANONLEN]
	cmp	edx, rL
	jle	1f
	mov	rO, ecx
	jmp	.Lafter
1:	mov	esi, ecx
	cmp	eax, CH_QUOTE
	je	2f
	call	.Lscan_unq
	jmp	3f
2:	call	.Lscanq
	inc	eax
3:	mov	rO, eax
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, dword ptr [rsi + CFG_ANONLEN]
	mov	rsi, qword ptr [rsi + CFG_ANON]
	call	.Lwrite_mem
	inc	dword ptr [FP + FR_ANONS]
	add	rL, rO
	sub	rL, dword ptr [FP + FR_N1]
	mov	rsi, qword ptr [FP + FR_CFG]
	sub	rL, dword ptr [rsi + CFG_ANONLEN]
	mov	rM, rO
	mov	rF, rO
	jmp	.Lpm_check
.Lm_anon_struct:
	dec	rL
	cmp	ecx, rL
	jl	1f
	mov	rO, ecx
	jmp	.Lafter
1:	cmp	eax, CH_LBRACKET
	sete	dl
	PUSHBR(dl)
	lea	rM, [rcx + 1]
	lea	rO, [rcx + 1]
	jmp	.Lan_entry

.Lpm_check:
	mov	eax, dword ptr [FP + FR_PM]
	cmp	eax, -1
	je	.Lloop
	dec	eax
	mov	dword ptr [FP + FR_PM], eax
	jnz	.Lloop
	jmp	.Lfallback                  /* max path matches reached: left to Java */

/* ------------------------------------------------------------------------------------------------ */
/* skipObjectOrArrayMaxSizeMaxStringLength(..), continues the main loop when done                   */
/* ------------------------------------------------------------------------------------------------ */
.Lsk_entry:
	lea	eax, [qBL - 1]
	mov	dword ptr [FP + FR_LLIM], eax
.Lsk_loop:
	cmp	rO, rL
	jge	.Lloop
	CHK(rO)
	movsx	eax, byte ptr [BASE + qO]
	cmp	eax, 0x20
	jg	.Lsk_disp
	SMUPD
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	sub	rL, rO
	mov	esi, rO
	call	.Lskipws
	mov	rO, eax
	add	rL, eax
	mov	rF, eax
	movsx	eax, byte ptr [BASE + qO]
.Lsk_disp:
	cmp	eax, CH_QUOTE
	je	.Lsk_quote
	cmp	eax, CH_COMMA
	je	.Lsk_comma
	cmp	eax, CH_RBRACE
	je	.Lsk_close
	cmp	eax, CH_RBRACKET
	je	.Lsk_close
	cmp	eax, CH_LBRACE
	je	.Lsk_open
	cmp	eax, CH_LBRACKET
	je	.Lsk_open
	inc	rO
	jmp	.Lsk_loop
.Lsk_comma:
	mov	rM, rO
	inc	rO
	jmp	.Lsk_loop
.Lsk_open:
	dec	rL
	cmp	rO, rL
	jge	.Lloop
	cmp	eax, CH_LBRACKET
	sete	dl
	PUSHBR(dl)
	inc	rO
	mov	rM, rO
	jmp	.Lsk_loop
.Lsk_close:
	dec	rBL
	inc	rL
	inc	rO
	mov	rM, rO
	cmp	rBL, dword ptr [FP + FR_LLIM]
	je	.Lloop
	jmp	.Lsk_loop
.Lsk_quote:
	mov	esi, rO
	call	.Lscanq
	lea	ecx, [rax + 1]
	mov	edx, eax
	sub	edx, rO
	cmp	edx, dword ptr [FP + FR_MSL2]
	jge	1f
	mov	rO, ecx                     /* short key or value: nothing to do */
	jmp	.Lsk_loop
1:	mov	dword ptr [FP + FR_SE], eax
	CHK(ecx)
	movsx	edx, byte ptr [BASE + rcx]
	cmp	edx, CH_COLON
	je	.Lsk_key
	mov	dword ptr [FP + FR_SWS], 0
	cmp	edx, 0x20
	jg	.Lsk_value
	mov	esi, ecx
	call	.Lskipws
	mov	ecx, eax
	mov	edx, eax
	sub	edx, dword ptr [FP + FR_SE]
	dec	edx
	mov	dword ptr [FP + FR_SWS], edx
	cmp	byte ptr [BASE + rcx], CH_COLON
	jne	.Lsk_value
	add	rL, edx
	jmp	.Lsk_key
.Lsk_value:
	mov	dword ptr [FP + FR_SN1], ecx
	SMUPD
	mov	esi, rO
	mov	edx, rF
	mov	ecx, dword ptr [FP + FR_SE]
	call	.Laddmaxlen
	add	rL, eax
	cmp	dword ptr [FP + FR_SE], rL
	jl	2f
	mov	rOS, rSM
	mov	rF, rM
	mov	rO, rM
	mov	rL, rM
	jmp	.Lloop
2:	add	rL, dword ptr [FP + FR_SWS]
	mov	ecx, dword ptr [FP + FR_SN1]
	mov	rO, ecx
	mov	rF, ecx
	jmp	.Lsk_loop
.Lsk_key:                               /* ecx = index of ':' */
	mov	dword ptr [FP + FR_SN1], ecx
	SMUPD
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_SE]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	mov	al, CH_COLON
	call	.Lwrite_byte
	mov	ecx, dword ptr [FP + FR_SN1]
	inc	ecx
	mov	rO, ecx
	CHK(ecx)
	cmp	byte ptr [BASE + rcx], 0x20
	jg	3f
	mov	esi, ecx
	call	.Lskipws
	mov	ecx, eax
	add	rL, eax
	sub	rL, rO
3:	mov	rF, ecx
	mov	rO, ecx
	jmp	.Lsk_loop

/* ------------------------------------------------------------------------------------------------ */
/* anonymizeObjectOrArrayMaxSize(..), continues with the path match count when done                 */
/* ------------------------------------------------------------------------------------------------ */
.Lan_entry:
	lea	eax, [qBL - 1]
	mov	dword ptr [FP + FR_LLIM], eax
.Lan_loop:
	cmp	rO, rL
	jge	.Lpm_check
	CHK(rO)
	movsx	eax, byte ptr [BASE + qO]
	cmp	eax, 0x20
	jg	.Lan_disp
	SMUPD
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	sub	rL, rO
	mov	esi, rO
	call	.Lskipws
	mov	rO, eax
	add	rL, eax
	mov	rF, eax
	movsx	eax, byte ptr [BASE + qO]
.Lan_disp:
	cmp	eax, CH_QUOTE
	je	.Lan_quote
	cmp	eax, CH_COMMA
	je	.Lan_comma
	cmp	eax, CH_RBRACE
	je	.Lan_close
	cmp	eax, CH_RBRACKET
	je	.Lan_close
	cmp	eax, CH_LBRACE
	je	.Lan_open
	cmp	eax, CH_LBRACKET
	je	.Lan_open
	/* scalar value */
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, rO
	add	edx, dword ptr [rsi + CFG_ANONLEN]
	cmp	edx, rL
	jle	1f
	mov	rL, rO
	jmp	.Lpm_check
1:	SMUPD
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	ecx, rO
2:	inc	ecx
	CHK(ecx)
	movzx	eax, byte ptr [BASE + rcx]
	cmp	eax, CH_COMMA
	je	3f
	cmp	eax, CH_RBRACE
	je	3f
	cmp	eax, CH_RBRACKET
	je	3f
	jmp	2b
3:	mov	dword ptr [FP + FR_SN1], ecx
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, dword ptr [rsi + CFG_ANONLEN]
	mov	rsi, qword ptr [rsi + CFG_ANON]
	call	.Lwrite_mem
	inc	dword ptr [FP + FR_ANONS]
	mov	ecx, dword ptr [FP + FR_SN1]
	add	rL, ecx
	sub	rL, rO
	mov	rsi, qword ptr [FP + FR_CFG]
	sub	rL, dword ptr [rsi + CFG_ANONLEN]
	mov	rO, ecx
	mov	rF, ecx
	jmp	.Lan_loop
.Lan_comma:
	mov	rM, rO
	inc	rO
	jmp	.Lan_loop
.Lan_open:
	dec	rL
	cmp	rO, rL
	jge	.Lpm_check
	cmp	eax, CH_LBRACKET
	sete	dl
	PUSHBR(dl)
	inc	rO
	mov	rM, rO
	jmp	.Lan_loop
.Lan_close:
	dec	rBL
	inc	rL
	inc	rO
	mov	rM, rO
	cmp	rBL, dword ptr [FP + FR_LLIM]
	je	.Lpm_check
	jmp	.Lan_loop
.Lan_quote:
	mov	esi, rO
	call	.Lscanq
	mov	dword ptr [FP + FR_SE], eax
	lea	ecx, [rax + 1]
4:	LDBS(edx, ecx, rcx)
	cmp	edx, 0x20
	jg	5f
	inc	ecx
	jmp	4b
5:	cmp	edx, CH_COLON
	jne	.Lan_value
	/* was a key */
	cmp	ecx, rL
	jl	6f
	mov	rO, ecx
	jmp	.Lpm_check
6:	lea	eax, [rcx + 1]
	mov	edx, dword ptr [FP + FR_SE]
	inc	edx
	cmp	ecx, edx
	je	7f
	/* did skip whitespace */
	mov	dword ptr [FP + FR_SN1], ecx
	SMUPD
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_SE]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	mov	al, CH_COLON
	call	.Lwrite_byte
	mov	ecx, dword ptr [FP + FR_SN1]
	add	rL, ecx
	sub	rL, dword ptr [FP + FR_SE]
	dec	rL
	lea	rF, [rcx + 1]
	lea	eax, [rcx + 1]
7:	mov	rO, eax
	jmp	.Lan_loop
.Lan_value:
	mov	dword ptr [FP + FR_SN1], ecx
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, rO
	add	edx, dword ptr [rsi + CFG_ANONLEN]
	cmp	edx, rL
	jle	8f
	mov	rL, rO
	jmp	.Lpm_check
8:	SMUPD
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, dword ptr [rsi + CFG_ANONLEN]
	mov	rsi, qword ptr [rsi + CFG_ANON]
	call	.Lwrite_mem
	inc	dword ptr [FP + FR_ANONS]
	mov	ecx, dword ptr [FP + FR_SN1]
	add	rL, ecx
	sub	rL, rO
	mov	rsi, qword ptr [FP + FR_CFG]
	sub	rL, dword ptr [rsi + CFG_ANONLEN]
	mov	rO, ecx
	mov	rF, ecx
	jmp	.Lan_loop

/* ------------------------------------------------------------------------------------------------ */
/* after the loop: cut at the mark and close the structure                                          */
/* ------------------------------------------------------------------------------------------------ */
.Lafter:
	mov	dword ptr [FP + FR_KEPT], rM
	test	rBL, rBL
	jle	.Lafter_flat
	cmp	rM, rL
	jg	.Lclose
	call	.Lm2l
	cmp	eax, -1
	je	.Lafter_else
	cmp	eax, rL
	jg	.Lafter_else
	mov	dword ptr [FP + FR_KEPT], eax
	cmp	eax, rF
	jl	.Lclose
	mov	edx, eax
	sub	edx, rF
	mov	esi, rF
	call	.Lwrite
	jmp	.Lclose
.Lafter_else:
	cmp	rM, rF
	jl	1f
	lea	rSM, [qOS + qM]
	sub	rSM, rF
	mov	esi, rF
	mov	edx, rM
	sub	edx, rF
	call	.Lwrite
1:	mov	rOS, rSM
.Lclose:
	cmp	rOS, dword ptr [FP + FR_CAP]   /* setSize(streamMark) has no checks: neither here */
	ja	.Lfallback
	mov	eax, rOS
	mov	ecx, rBL
	add	rax, rcx
	mov	ecx, dword ptr [FP + FR_CAP]
	cmp	rax, rcx
	ja	.Lneed_capacity
	mov	ecx, rBL
2:	dec	ecx
	js	3f
	movzx	eax, byte ptr [FP + rcx + FR_BR]
	mov	edx, CH_RBRACE
	test	eax, eax
	mov	eax, CH_RBRACKET
	cmovz	eax, edx
	mov	edx, rOS
	mov	byte ptr [OUTB + rdx], al
	inc	rOS
	jmp	2b
3:	mov	ecx, dword ptr [FP + FR_KEPT]
	call	.Lhascontent
	test	eax, eax
	mov	eax, 0
	cmovnz	eax, rBL
	jmp	.Ldone
.Lafter_flat:
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	xor	eax, eax

.Ldone:                                 /* eax = level to return */
	cmp	rOS, dword ptr [FP + FR_CAP]
	ja	.Lfallback
	mov	rsi, qword ptr [FP + FR_STATE]
	mov	dword ptr [rsi + ST_RESULT], eax
	mov	dword ptr [rsi + ST_OS], rOS
	mov	eax, dword ptr [FP + FR_PRUNES]
	mov	dword ptr [rsi + ST_PRUNES], eax
	mov	eax, dword ptr [FP + FR_ANONS]
	mov	dword ptr [rsi + ST_ANONS], eax
	mov	eax, dword ptr [FP + FR_MSLC]
	mov	dword ptr [rsi + ST_MSLC], eax
	xor	eax, eax
.Lreturn:
	mov	rsp, FP
	add	rsp, FRAME
	pop	r15
	pop	r14
	pop	r13
	pop	r12
	pop	rbp
	pop	rbx
	vzeroupper
	ret
.Lfallback:
	mov	eax, STATUS_FALLBACK
	jmp	.Lreturn
.Lneed_capacity:
	mov	eax, STATUS_NEED_CAPACITY
	jmp	.Lreturn

/* ------------------------------------------------------------------------------------------------ */
/* subroutines                                                                                      */
/* ------------------------------------------------------------------------------------------------ */

/* stream.write(chars, esi, edx) */
	.p2align 4
.Lwrite:
	test	edx, edx
	js	.Lfallback
	jz	.Lwrite_empty
	mov	eax, esi
	mov	ecx, edx
	add	rax, rcx
	mov	ecx, dword ptr [FP + FR_N]
	cmp	rax, rcx                    /* also catches a negative offset */
	ja	.Lfallback
	mov	eax, rOS
	mov	ecx, edx
	add	rax, rcx
	mov	ecx, dword ptr [FP + FR_CAP]
	cmp	rax, rcx
	ja	.Lneed_capacity
	mov	eax, esi
	lea	rsi, [BASE + rax]
	mov	eax, rOS
	lea	rdi, [OUTB + rax]
	add	rOS, edx
	mov	ecx, edx
	jmp	.Lcopy
.Lwrite_empty:
	cmp	esi, dword ptr [FP + FR_N]
	ja	.Lfallback
	ret

/* write edx bytes from rsi (a message) */
.Lwrite_mem:
	test	edx, edx
	jz	1f
	mov	eax, rOS
	mov	ecx, edx
	add	rax, rcx
	mov	ecx, dword ptr [FP + FR_CAP]
	cmp	rax, rcx
	ja	.Lneed_capacity
	mov	eax, rOS
	lea	rdi, [OUTB + rax]
	add	rOS, edx
	mov	ecx, edx
	jmp	.Lcopy
1:	ret

/* write the byte in al */
.Lwrite_byte:
	cmp	rOS, dword ptr [FP + FR_CAP]
	jae	.Lneed_capacity
	mov	ecx, rOS
	mov	byte ptr [OUTB + rcx], al
	inc	rOS
	ret

/* copy rcx (> 0) bytes from rsi to rdi, exact size (no reads or writes outside the ranges) */
	.p2align 4
.Lcopy:
	cmp	rcx, 16
	jae	.Lcopy16
	cmp	ecx, 8
	jae	.Lcopy8
	cmp	ecx, 4
	jae	.Lcopy4
	movzx	eax, byte ptr [rsi]
	mov	byte ptr [rdi], al
	movzx	eax, byte ptr [rsi + rcx - 1]
	mov	byte ptr [rdi + rcx - 1], al
	cmp	ecx, 3
	jne	1f
	movzx	eax, byte ptr [rsi + 1]
	mov	byte ptr [rdi + 1], al
1:	ret
.Lcopy4:
	mov	eax, dword ptr [rsi]
	mov	edx, dword ptr [rsi + rcx - 4]
	mov	dword ptr [rdi], eax
	mov	dword ptr [rdi + rcx - 4], edx
	ret
.Lcopy8:
	mov	rax, qword ptr [rsi]
	mov	rdx, qword ptr [rsi + rcx - 8]
	mov	qword ptr [rdi], rax
	mov	qword ptr [rdi + rcx - 8], rdx
	ret
.Lcopy16:
	cmp	rcx, 32
	ja	.Lcopy32
	vmovdqu	xmm0, xmmword ptr [rsi]
	vmovdqu	xmm1, xmmword ptr [rsi + rcx - 16]
	vmovdqu	xmmword ptr [rdi], xmm0
	vmovdqu	xmmword ptr [rdi + rcx - 16], xmm1
	ret
.Lcopy32:
	cmp	rcx, 64
	ja	.Lcopy64
	vmovdqu	ymm0, ymmword ptr [rsi]
	vmovdqu	ymm1, ymmword ptr [rsi + rcx - 32]
	vmovdqu	ymmword ptr [rdi], ymm0
	vmovdqu	ymmword ptr [rdi + rcx - 32], ymm1
	ret
.Lcopy64:
	cmp	rcx, 4096
	jae	.Lcopy_rep
	vmovdqu	ymm1, ymmword ptr [rsi + rcx - 32]
	lea	rdx, [rdi + rcx - 32]
2:	vmovdqu	ymm0, ymmword ptr [rsi]
	vmovdqu	ymmword ptr [rdi], ymm0
	add	rsi, 32
	add	rdi, 32
	sub	rcx, 32
	cmp	rcx, 32
	ja	2b
	vmovdqu	ymmword ptr [rdx], ymm1
	ret
.Lcopy_rep:
	rep movsb
	ret

/* skipWhitespace(chars, esi): first index after esi which is not whitespace (signed byte > 0x20) */
	.p2align 4
.Lskipws:
	lea	eax, [rsi + 1]
	mov	edx, dword ptr [FP + FR_N]
	/* the next byte first: in compact JSON it is rarely whitespace, and a predicted branch
	   gives the result without waiting for a vector compare */
	cmp	eax, edx
	jae	.Lfallback
	cmp	byte ptr [BASE + rax], 0x20
	jg	4f
	lea	ecx, [rdx - 32]
1:	cmp	eax, ecx
	jg	3f
	vmovdqu	ymm0, ymmword ptr [BASE + rax]
	vpcmpgtb ymm0, ymm0, ymm15
	vpmovmskb edi, ymm0
	test	edi, edi
	jnz	2f
	add	eax, 32
	jmp	1b
2:	tzcnt	edi, edi
	add	eax, edi
	ret
3:	cmp	eax, edx
	jae	.Lfallback
	cmp	byte ptr [BASE + rax], 0x20
	jg	4f
	inc	eax
	jmp	3b
4:	ret

/* scanQuotedValue(chars, esi): index of the closing quote.
   The quotes of the last 64 bytes compared are kept (FR_QMASK, from FR_QBASE): the next string often starts and
   ends within them, and is then found with a shift, so that the result waits only for the start index, not for
   a vector load and compare. Otherwise the vector scan, as without, but 64 bytes at a time. */
	.p2align 4
.Lscanq:
	lea	eax, [rsi + 1]
	mov	ecx, eax
	sub	ecx, dword ptr [FP + FR_QBASE]
	cmp	ecx, 64
	jae	.Lsq_vector                 /* not within them (unsigned: nor before) */
	mov	rdx, qword ptr [FP + FR_QMASK]
	shr	rdx, cl
	tzcnt	rdx, rdx
	jc	.Lsq_vector                 /* none at or after eax within them */
	add	eax, edx
	jmp	.Lsq_check
.Lsq_vector:
	mov	edx, dword ptr [FP + FR_N]
	lea	ecx, [rdx - 64]
.Lsq_loop64:
	cmp	eax, ecx
	jg	.Lsq_32
	vpcmpeqb ymm0, ymm14, ymmword ptr [BASE + rax]
	vpcmpeqb ymm1, ymm14, ymmword ptr [BASE + rax + 32]
	vpmovmskb edi, ymm0
	vpmovmskb esi, ymm1
	shl	rsi, 32
	or	rsi, rdi
	jnz	.Lsq_hit64
	add	eax, 64
	jmp	.Lsq_loop64
.Lsq_hit64:
	mov	dword ptr [FP + FR_QBASE], eax
	mov	qword ptr [FP + FR_QMASK], rsi
	test	edi, edi                    /* the first 32 bytes on their own: no wait for the others */
	jz	1f
	tzcnt	edi, edi
	add	eax, edi
	jmp	.Lsq_check
1:	tzcnt	rsi, rsi
	add	eax, esi
	jmp	.Lsq_check
.Lsq_32:                                /* near the end of the array: 32 bytes at a time, then one at a time */
	add	ecx, 32
.Lsq_loop:
	cmp	eax, ecx
	jg	.Lsq_tail
	vpcmpeqb ymm0, ymm14, ymmword ptr [BASE + rax]
	vpmovmskb edi, ymm0
	test	edi, edi
	jnz	.Lsq_hit
	add	eax, 32
	jmp	.Lsq_loop
.Lsq_hit:
	tzcnt	edi, edi
	add	eax, edi
.Lsq_check:
	cmp	byte ptr [BASE + rax - 1], CH_BACKSLASH
	jne	.Lsq_ret
	/* is there an even number of slashes behind the quote? */
	lea	edi, [rax - 2]
1:	test	edi, edi
	js	.Lfallback
	cmp	byte ptr [BASE + rdi], CH_BACKSLASH
	jne	2f
	dec	edi
	jmp	1b
2:	mov	esi, eax
	sub	esi, edi
	test	esi, 1
	jnz	.Lsq_ret
	mov	esi, eax                    /* an escaped quote: on from the next byte */
	jmp	.Lscanq
.Lsq_tail:
	cmp	eax, edx
	jae	.Lfallback
	cmp	byte ptr [BASE + rax], CH_QUOTE
	je	.Lsq_check
	inc	eax
	jmp	.Lsq_tail
.Lsq_ret:
	ret

/* scanBeyondUnquotedValue(chars, esi) */
.Lscan_unq:
	mov	eax, esi
	mov	edx, dword ptr [FP + FR_N]
1:	inc	eax
	cmp	eax, edx
	jae	.Lfallback
	movzx	ecx, byte ptr [BASE + rax]
	cmp	ecx, CH_COMMA
	je	2f
	cmp	ecx, CH_RBRACE
	je	2f
	cmp	ecx, CH_RBRACKET
	je	2f
	cmp	ecx, CH_SPACE
	je	2f
	cmp	ecx, CH_CR
	je	2f
	cmp	ecx, CH_TAB
	je	2f
	cmp	ecx, CH_LF
	je	2f
	jmp	1b
2:	ret

/* skipObjectOrArray(chars, esi). The bytes are told apart by .Lskipclass: most do nothing. */
.Lskip_oa:
	mov	eax, esi
	mov	edi, 1
	mov	edx, dword ptr [FP + FR_N]
	lea	rsi, [rip + .Lskipclass]
1:	inc	eax
	cmp	eax, edx
	jae	.Lfallback
	movzx	ecx, byte ptr [BASE + rax]
	movzx	ecx, byte ptr [rsi + rcx]
	test	ecx, ecx
	jz	1b
	cmp	ecx, SC_QUOTE
	je	5f
	cmp	ecx, SC_WS
	je	7f
	cmp	ecx, SC_TN
	je	4f
	cmp	ecx, SC_F
	je	6f
	test	ecx, 1                      /* ']' and '}' are odd */
	jnz	3f
	inc	edi
	jmp	1b
3:	dec	edi
	jnz	1b
	inc	eax
	ret
4:	add	eax, 3
	jmp	1b
6:	add	eax, 4
	jmp	1b
5:	push	rdi
	mov	esi, eax
	call	.Lscanq
	pop	rdi
	mov	edx, dword ptr [FP + FR_N]
	lea	rsi, [rip + .Lskipclass]
	jmp	1b
7:	SKIPWS_RUN
	lea	rsi, [rip + .Lskipclass]
	jmp	1b

/* PathItem.constrain(level): rsi = item, edx = level */
.Lconstrain:
	mov	rax, rsi
1:	cmp	dword ptr [rax + PN_LEVEL], edx
	jle	2f
	mov	rax, qword ptr [rax + PN_PARENT]
	test	rax, rax
	jz	.Lfallback
	jmp	1b
2:	ret

/* PathItem.matchPath(level, chars, start, end): rsi = item, edx = level, ecx = start, edi = end */
.Lmatchpath:
	mov	eax, dword ptr [rsi + PN_TYPE]
	cmp	eax, T_END
	je	.Lfallback                  /* throws in Java */
	cmp	edx, dword ptr [rsi + PN_LEVEL]
	jne	.Lmp_self
	cmp	eax, T_STAR
	je	.Lmp_next_item
	push	rbx
	mov	qword ptr [FP + FR_MPNODE], rsi
	mov	dword ptr [FP + FR_MPBS], -1
	mov	edx, edi
	sub	edx, ecx                    /* key length */
	mov	eax, ecx
	lea	rcx, [BASE + rax]           /* key */
	mov	eax, dword ptr [rsi + PN_COUNT]
	mov	dword ptr [FP + FR_MPCNT], eax
	mov	rsi, qword ptr [rsi + PN_KEYS]
.Lmp_key:
	cmp	dword ptr [FP + FR_MPCNT], 0
	je	.Lmp_nomatch
	mov	eax, dword ptr [rsi + KE_LEN]
	cmp	eax, edx
	je	.Lmp_cmp
	jg	.Lmp_skip
	/* the key is longer than the name: an encoded key might still match, leave that to Java */
	cmp	dword ptr [FP + FR_MPBS], 0
	je	.Lmp_skip
	xor	eax, eax
1:	cmp	eax, edx
	jge	2f
	cmp	byte ptr [rcx + rax], CH_BACKSLASH
	je	.Lfallback
	inc	eax
	jmp	1b
2:	mov	dword ptr [FP + FR_MPBS], 0
	jmp	.Lmp_skip
.Lmp_cmp:
	mov	rdi, qword ptr [rsi + KE_PTR]
	xor	eax, eax
3:	cmp	eax, edx
	jge	.Lmp_hit
	movzx	ebx, byte ptr [rdi + rax]
	cmp	bl, byte ptr [rcx + rax]
	jne	.Lmp_skip
	inc	eax
	jmp	3b
.Lmp_hit:
	mov	rax, qword ptr [rsi + KE_NEXT]
	pop	rbx
	ret
.Lmp_skip:
	add	rsi, KE_SIZE
	dec	dword ptr [FP + FR_MPCNT]
	jmp	.Lmp_key
.Lmp_nomatch:
	mov	rsi, qword ptr [FP + FR_MPNODE]
	pop	rbx
	cmp	dword ptr [rsi + PN_TYPE], T_STARMULTI
	jne	.Lmp_self
.Lmp_next_item:
	mov	rax, qword ptr [rsi + PN_NEXT]
	ret
.Lmp_self:
	mov	rax, rsi
	ret

/* AnyPathFilters.matchPath(chars, start, end): ecx = start, edi = end; eax = filter type or 0 */
.Lanymatch:
	mov	edx, edi
	sub	edx, ecx
	jle	.Lam_none
	mov	eax, ecx
	lea	rcx, [BASE + rax]
	movzx	eax, byte ptr [rcx]
	mov	rsi, qword ptr [FP + FR_CFG]
	cmp	eax, CH_BACKSLASH
	je	1f
	cmp	byte ptr [rsi + CFG_FIRST + rax], 0
	je	.Lam_none
1:	push	rbx
	mov	eax, dword ptr [rsi + CFG_ANYN]
	mov	dword ptr [FP + FR_AMCNT], eax
	mov	rsi, qword ptr [rsi + CFG_ANY]
2:	cmp	dword ptr [FP + FR_AMCNT], 0
	je	.Lam_encoded
	cmp	dword ptr [rsi + AE_LEN], edx
	jne	4f
	mov	rdi, qword ptr [rsi + AE_PTR]
	xor	eax, eax
3:	cmp	eax, edx
	jge	.Lam_hit
	movzx	ebx, byte ptr [rdi + rax]
	cmp	bl, byte ptr [rcx + rax]
	jne	4f
	inc	eax
	jmp	3b
4:	add	rsi, AE_SIZE
	dec	dword ptr [FP + FR_AMCNT]
	jmp	2b
.Lam_hit:
	mov	eax, dword ptr [rsi + AE_TYPE]
	pop	rbx
	ret
.Lam_encoded:
	pop	rbx
	/* a backslash within the longest name: an encoded key might match, leave that to Java */
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	eax, dword ptr [rsi + CFG_ANYENC]
	cmp	eax, edx
	cmovg	eax, edx
	xor	esi, esi
5:	cmp	esi, eax
	jge	.Lam_none
	cmp	byte ptr [rcx + rsi], CH_BACKSLASH
	je	.Lfallback
	inc	esi
	jmp	5b
.Lam_none:
	xor	eax, eax
	ret

/* MaxSizeJsonFilter.markToLimit(chars, offset, maxReadLimit, maxSizeLimit, mark) from the registers */
.Lm2l:
	lea	ecx, [qO - 1]               /* previousOffset */
1:	cmp	rM, ecx
	jg	.Lm2l_none
	LDBS(edx, ecx, rcx)
	cmp	edx, 0x20
	jg	2f
	test	edx, edx
	js	2f
	dec	ecx
	jmp	1b
2:	cmp	edx, CH_LBRACE
	je	.Lm2l_none
	cmp	edx, CH_LBRACKET
	je	.Lm2l_none
	cmp	edx, CH_COMMA
	je	.Lm2l_none
	cmp	ecx, rL
	jge	.Lm2l_none
	mov	esi, rO                     /* nextOffset */
3:	cmp	esi, dword ptr [FP + FR_R]
	jge	.Lm2l_none
	LDBS(edx, esi, rsi)
	cmp	edx, 0x20
	jg	4f
	test	edx, edx
	js	4f
	inc	esi
	jmp	3b
4:	cmp	edx, CH_COMMA
	je	5f
	cmp	edx, CH_RBRACKET
	je	5f
	cmp	edx, CH_RBRACE
	je	5f
	jmp	.Lm2l_none
5:	lea	eax, [rcx + 1]
	ret
.Lm2l_none:
	mov	eax, -1
	ret

/* MaxSizeJsonFilter.hasContent(chars, ecx, maxReadLimit) */
.Lhascontent:
	mov	edx, dword ptr [FP + FR_R]
1:	cmp	ecx, edx
	jge	3f
	LDBS(eax, ecx, rcx)
	cmp	eax, 0x20
	jg	2f
	test	eax, eax
	js	2f
	inc	ecx
	jmp	1b
2:	cmp	eax, CH_RBRACE
	je	4f
	cmp	eax, CH_RBRACKET
	je	4f
	mov	eax, 1
	ret
4:	inc	ecx
	jmp	1b
3:	xor	eax, eax
	ret

/* ByteArrayWhitespaceFilter.addMaxLength(chars, offset = esi, stream, flushOffset = edx, endQuoteIndex = ecx, ..): eax = remove */
.Laddmaxlen:
	mov	dword ptr [FP + FR_AM_F], edx
	mov	dword ptr [FP + FR_AM_E], ecx
	mov	eax, dword ptr [FP + FR_MSL2]
	lea	esi, [rsi + rax - 1]        /* offset + maxStringLength + 1 */
	call	.Lalign
	mov	dword ptr [FP + FR_AM_AL], eax
	mov	ecx, dword ptr [FP + FR_AM_E]
	sub	ecx, eax                    /* removed */
	mov	dword ptr [FP + FR_AM_RM], ecx
	mov	edi, ecx
	call	.Ldigits
	mov	ecx, dword ptr [FP + FR_AM_RM]
	mov	rsi, qword ptr [FP + FR_CFG]
	sub	ecx, dword ptr [rsi + CFG_TRUNCLEN]
	sub	ecx, eax                    /* remove */
	test	ecx, ecx
	jle	1f
	mov	dword ptr [FP + FR_AM_RES], ecx
	mov	esi, dword ptr [FP + FR_AM_F]
	mov	edx, dword ptr [FP + FR_AM_AL]
	sub	edx, esi
	call	.Lwrite
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, dword ptr [rsi + CFG_TRUNCLEN]
	mov	rsi, qword ptr [rsi + CFG_TRUNC]
	call	.Lwrite_mem
	mov	edi, dword ptr [FP + FR_AM_RM]
	call	.Lwrite_int
	mov	al, CH_QUOTE
	call	.Lwrite_byte
	inc	dword ptr [FP + FR_MSLC]
	mov	eax, dword ptr [FP + FR_AM_RES]
	ret
1:	mov	esi, dword ptr [FP + FR_AM_F]
	mov	edx, dword ptr [FP + FR_AM_E]
	sub	edx, esi
	inc	edx
	call	.Lwrite
	xor	eax, eax
	ret

/* AbstractJsonFilter.lengthToDigits(edi) */
.Ldigits:
	mov	eax, 1
	cmp	edi, 10
	jl	1f
	mov	eax, 2
	cmp	edi, 100
	jl	1f
	mov	eax, 3
	cmp	edi, 1000
	jl	1f
	mov	eax, 4
	cmp	edi, 10000
	jl	1f
	mov	eax, 5
	cmp	edi, 100000
	jl	1f
	mov	eax, 6
	cmp	edi, 1000000
	jl	1f
	mov	eax, 7
	cmp	edi, 10000000
	jl	1f
	mov	eax, 8
	cmp	edi, 100000000
	jl	1f
	mov	eax, 9
	cmp	edi, 1000000000
	jl	1f
	mov	eax, 10
1:	ret

/* writeInt(edi), edi > 0 */
.Lwrite_int:
	test	edi, edi
	jle	.Lfallback
	mov	eax, edi
	lea	rsi, [FP + FR_DIG + 16]
	mov	ecx, 10
1:	xor	edx, edx
	div	ecx
	add	dl, 0x30
	dec	rsi
	mov	byte ptr [rsi], dl
	test	eax, eax
	jnz	1b
	lea	rdx, [FP + FR_DIG + 16]
	sub	rdx, rsi
	jmp	.Lwrite_mem

/* ByteArrayRangesFilter.getStringAlignment(chars, esi) */
.Lalign:
	mov	eax, esi                    /* start */
	lea	ecx, [rax - 1]
	LDBS(edx, ecx, rcx)
	test	edx, 0x80
	jz	.Lal_ascii
	/* multi-byte character: rewind to its first byte */
1:	LDBS(edx, ecx, rcx)
	mov	edi, edx
	and	edi, 0xC0
	cmp	edi, 0x80
	jne	2f
	dec	ecx
	jmp	1b
2:	mov	edi, 2
	mov	esi, edx
	and	esi, 0xE0
	cmp	esi, 0xE0
	jne	3f
	mov	edi, 3
3:	mov	esi, edx
	and	esi, 0xF0
	cmp	esi, 0xF0
	jne	4f
	mov	edi, 4
4:	add	edi, ecx
	cmp	edi, eax
	je	.Lal_ascii
	mov	eax, ecx                    /* exclude the incomplete character */
.Lal_ascii:
	LDBS(edx, eax, rax)
	movzx	edx, dl
	lea	rsi, [rip + .Lctype]
	test	byte ptr [rsi + rdx], 1
	jz	.Lal_nothex
	lea	ecx, [rax - 1]
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_BACKSLASH
	je	.Lal_nothex
	/* index = start - 1, with the post-decrements of the Java conditions */
	LDBS(edx, ecx, rcx)
	dec	ecx
	cmp	edx, CH_U
	jne	.Lal_s2
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_BACKSLASH
	jne	.Lal_s2
	mov	edi, 2
	jmp	.Lal_got
.Lal_s2:
	LDBS(edx, ecx, rcx)
	dec	ecx
	cmp	edx, CH_U
	jne	.Lal_s3
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_BACKSLASH
	jne	.Lal_s3
	mov	edi, 3
	jmp	.Lal_got
.Lal_s3:
	test	ecx, ecx
	jle	.Lal_surrogate
	LDBS(edx, ecx, rcx)
	dec	ecx
	cmp	edx, CH_U
	jne	.Lal_s4
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_BACKSLASH
	jne	.Lal_s4
	mov	edi, 4
	jmp	.Lal_got
.Lal_s4:
	test	ecx, ecx
	jle	.Lal_surrogate
	LDBS(edx, ecx, rcx)
	dec	ecx
	cmp	edx, CH_U
	jne	.Lal_surrogate
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_BACKSLASH
	jne	.Lal_surrogate
	mov	edi, 5
.Lal_got:
	mov	esi, 1                      /* slashCount */
5:	mov	edx, ecx
	sub	edx, esi
	LDBS(edx, edx, rdx)
	cmp	edx, CH_BACKSLASH
	jne	6f
	inc	esi
	jmp	5b
6:	test	esi, 1
	jz	.Lal_surrogate
	sub	eax, edi
	jmp	.Lal_surrogate
.Lal_nothex:
	lea	ecx, [rax - 1]
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_BACKSLASH
	jne	.Lal_surrogate
	mov	esi, 2
7:	mov	edx, eax
	sub	edx, esi
	LDBS(edx, edx, rdx)
	cmp	edx, CH_BACKSLASH
	jne	8f
	inc	esi
	jmp	7b
8:	test	esi, 1
	jnz	.Lal_surrogate
	dec	eax
.Lal_surrogate:
	/* do not split an escaped surrogate pair */
	cmp	eax, 6
	jle	.Lal_ret
	lea	ecx, [rax - 6]
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_BACKSLASH
	jne	.Lal_ret
	lea	ecx, [rax - 5]
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_U
	jne	.Lal_ret
	lea	ecx, [rax - 4]
	LDBS(edx, ecx, rcx)
	cmp	edx, CH_D_UPPER
	je	10f
	cmp	edx, CH_D_LOWER
	jne	.Lal_ret
10:	lea	rsi, [rip + .Lctype]
	lea	ecx, [rax - 3]
	LDBS(edx, ecx, rcx)
	movzx	edx, dl
	test	byte ptr [rsi + rdx], 2
	jz	.Lal_ret
	lea	ecx, [rax - 2]
	LDBS(edx, ecx, rcx)
	movzx	edx, dl
	test	byte ptr [rsi + rdx], 1
	jz	.Lal_ret
	lea	ecx, [rax - 1]
	LDBS(edx, ecx, rcx)
	movzx	edx, dl
	test	byte ptr [rsi + rdx], 1
	jz	.Lal_ret
	mov	esi, 7
11:	mov	edx, eax
	sub	edx, esi
	LDBS(edx, edx, rdx)
	cmp	edx, CH_BACKSLASH
	jne	12f
	inc	esi
	jmp	11b
12:	test	esi, 1
	jz	.Lal_ret
	sub	eax, 6
.Lal_ret:
	ret

	.size	jlf_process_max_size, .-jlf_process_max_size

/* ================================================================================================ */
/* The pass for documents which fit within the max size:                                           */
/* PathMaxStringLengthRemoveWhitespaceJsonFilter.process(byte[], ..), with                         */
/* ByteArrayWhitespaceFilter.skipObjectMaxStringLength(..) and anonymizeObjectOrArray(..)          */
/* and ByteArrayRangesFilter.skipArray(..) / skipObject(..).                                        */
/*                                                                                                  */
/* int32 jlf_process_fits(const config *cfg, const int8 *chars, int64 charsLength,                 */
/*                        int8 *out, int64 outCapacity, int32 *state)                              */
/* state in: ST_OFFSET, ST_R (the limit, after trailing whitespace), ST_PM, ST_OS                  */
/* Registers as above, except that rL holds the limit and rBL counts levels in the sub-loops.      */
/* ================================================================================================ */
	.globl	jlf_process_fits
	.type	jlf_process_fits, @function
	.p2align 5
jlf_process_fits:
	push	rbx
	push	rbp
	push	r12
	push	r13
	push	r14
	push	r15
	sub	rsp, FRAME
	mov	eax, r8d
	mov	FP, rsp
	mov	dword ptr [FP + FR_QBASE], 0x80000000  /* no quotes compared yet */
	mov	dword ptr [FP + FR_CAP], eax
	mov	qword ptr [FP + FR_STATE], r9
	mov	qword ptr [FP + FR_CFG], rdi
	mov	dword ptr [FP + FR_N], edx
	mov	BASE, rsi
	mov	OUTB, rcx

	mov	eax, 0x20202020
	vmovd	xmm15, eax
	vpbroadcastd ymm15, xmm15
	mov	eax, 0x22222222
	vmovd	xmm14, eax
	vpbroadcastd ymm14, xmm14

	mov	eax, dword ptr [rdi + CFG_MSL2]
	mov	dword ptr [FP + FR_MSL2], eax
	mov	eax, dword ptr [rdi + CFG_ANYN]
	mov	dword ptr [FP + FR_ANYN], eax
	mov	rax, qword ptr [rdi + CFG_ROOT]
	mov	qword ptr [FP + FR_P], rax

	mov	rsi, r9
	mov	rO, dword ptr [rsi + ST_OFFSET]
	mov	rL, dword ptr [rsi + ST_R]          /* limit */
	mov	dword ptr [FP + FR_R], rL
	mov	rF, rO
	mov	eax, dword ptr [rsi + ST_PM]
	mov	dword ptr [FP + FR_PM], eax
	mov	rOS, dword ptr [rsi + ST_OS]
	xor	eax, eax
	mov	dword ptr [FP + FR_LV], eax
	mov	dword ptr [FP + FR_PRUNES], eax
	mov	dword ptr [FP + FR_ANONS], eax
	mov	dword ptr [FP + FR_MSLC], eax
	cmp	rOS, dword ptr [FP + FR_CAP]
	ja	.Lfallback

	.p2align 4
.Lf_loop:
	cmp	rO, rL
	jge	.Lf_end
	CHK(rO)
	movsx	eax, byte ptr [BASE + qO]
	cmp	eax, 0x20
	jg	.Lf_disp
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	esi, rO
	call	.Lskipws
	mov	rO, eax
	mov	rF, eax
	movsx	eax, byte ptr [BASE + qO]
.Lf_disp:
	cmp	eax, CH_QUOTE
	je	.Lf_quote
	cmp	eax, CH_RBRACE
	je	.Lf_rbrace
	cmp	eax, CH_LBRACE
	je	.Lf_lbrace
	inc	rO
	jmp	.Lf_loop

.Lf_lbrace:
	cmp	dword ptr [FP + FR_ANYN], 0
	jne	1f
	mov	rax, qword ptr [FP + FR_P]
	mov	edx, dword ptr [FP + FR_LV]
	cmp	edx, dword ptr [rax + PN_LEVEL]
	jle	1f
	/* deeper than any path: only max string length and whitespace */
	inc	rO
	jmp	.Lfs_entry
1:	inc	dword ptr [FP + FR_LV]
	inc	rO
	jmp	.Lf_loop

.Lf_rbrace:
	mov	rsi, qword ptr [FP + FR_P]
	mov	edx, dword ptr [FP + FR_LV]
	call	.Lconstrain
	mov	qword ptr [FP + FR_P], rax
	dec	dword ptr [FP + FR_LV]
	inc	rO
	jmp	.Lf_loop

.Lf_quote:
	mov	esi, rO
	call	.Lscanq
	mov	dword ptr [FP + FR_E], eax
	mov	esi, eax
	call	.Lskipws                    /* the first non-whitespace after the closing quote */
	mov	dword ptr [FP + FR_N1], eax
	cmp	byte ptr [BASE + rax], CH_COLON
	je	.Lf_key
	/* a value */
	mov	eax, dword ptr [FP + FR_E]
	sub	eax, rO
	cmp	eax, dword ptr [FP + FR_MSL2]
	jl	1f
	mov	esi, rO
	mov	edx, rF
	mov	ecx, dword ptr [FP + FR_E]
	call	.Laddmaxlen
	jmp	2f
1:	mov	esi, rF
	mov	edx, dword ptr [FP + FR_E]
	sub	edx, rF
	inc	edx
	call	.Lwrite
2:	mov	ecx, dword ptr [FP + FR_N1]
	mov	rO, ecx
	mov	rF, ecx
	jmp	.Lf_loop

.Lf_key:
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_E]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	/* pathItem = pathItem.constrain(level).matchPath(level, chars, offset + 1, endQuoteIndex) */
	mov	rsi, qword ptr [FP + FR_P]
	mov	edx, dword ptr [FP + FR_LV]
	call	.Lconstrain
	mov	rsi, rax
	mov	edx, dword ptr [FP + FR_LV]
	lea	ecx, [qO + 1]
	mov	edi, dword ptr [FP + FR_E]
	call	.Lmatchpath
	xor	ecx, ecx
	cmp	dword ptr [rax + PN_TYPE], T_END
	jne	1f
	mov	ecx, dword ptr [rax + PN_FTYPE]
	mov	dword ptr [FP + FR_FT], ecx
	mov	rsi, rax
	mov	edx, dword ptr [FP + FR_LV]
	call	.Lconstrain
	mov	ecx, dword ptr [FP + FR_FT]
1:	mov	qword ptr [FP + FR_P], rax
	mov	dword ptr [FP + FR_FT], ecx
	cmp	dword ptr [FP + FR_ANYN], 0
	je	2f
	cmp	ecx, FT_PRUNE
	je	2f
	lea	ecx, [qO + 1]
	mov	edi, dword ptr [FP + FR_E]
	call	.Lanymatch
	cmp	eax, dword ptr [FP + FR_FT]
	jle	2f
	mov	dword ptr [FP + FR_FT], eax
2:	mov	ecx, dword ptr [FP + FR_N1]  /* the colon */
	cmp	dword ptr [FP + FR_FT], 0
	jne	3f
	/* not filtered: the colon is flushed later */
	mov	rF, ecx
	mov	rO, ecx
	jmp	.Lf_loop
3:	mov	al, CH_COLON
	call	.Lwrite_byte
	mov	esi, dword ptr [FP + FR_N1]
	call	.Lskipws
	mov	ecx, eax                    /* the value */
	mov	dword ptr [FP + FR_N1], ecx
	movsx	eax, byte ptr [BASE + rcx]
	cmp	eax, CH_LBRACKET
	je	.Lf_struct
	cmp	eax, CH_LBRACE
	je	.Lf_struct
	mov	esi, ecx
	cmp	eax, CH_QUOTE
	je	4f
	call	.Lscan_unq
	jmp	5f
4:	call	.Lscanq
	inc	eax
5:	mov	rO, eax
	mov	rF, eax
	call	.Lf_write_message
	jmp	.Lf_pm_check
.Lf_struct:
	cmp	dword ptr [FP + FR_FT], FT_PRUNE
	jne	6f
	mov	esi, ecx
	call	.Lskip_typed                /* skipArray(..) or skipObject(..) */
	mov	rO, eax
	mov	rF, eax
	call	.Lf_write_message
	jmp	.Lf_pm_check
6:	mov	rF, ecx
	lea	rO, [rcx + 1]
	jmp	.Lfa_entry

/* write the prune or anonymize message for FR_FT, and count it */
.Lf_write_message:
	mov	rsi, qword ptr [FP + FR_CFG]
	cmp	dword ptr [FP + FR_FT], FT_PRUNE
	jne	1f
	mov	edx, dword ptr [rsi + CFG_PRUNELEN]
	mov	rsi, qword ptr [rsi + CFG_PRUNE]
	inc	dword ptr [FP + FR_PRUNES]
	jmp	.Lwrite_mem
1:	mov	edx, dword ptr [rsi + CFG_ANONLEN]
	mov	rsi, qword ptr [rsi + CFG_ANON]
	inc	dword ptr [FP + FR_ANONS]
	jmp	.Lwrite_mem

.Lf_pm_check:
	mov	eax, dword ptr [FP + FR_PM]
	cmp	eax, -1
	je	.Lf_loop
	dec	eax
	mov	dword ptr [FP + FR_PM], eax
	jnz	.Lf_loop
	jmp	.Lfallback                  /* max path matches reached: left to Java */

.Lf_end:
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	xor	eax, eax
	jmp	.Ldone

/* ------------------------------------------------------------------------------------------------ */
/* skipObjectMaxStringLength(chars, offset, ..): rO after '{', rF the flush offset                  */
/* ------------------------------------------------------------------------------------------------ */
.Lfs_entry:
	mov	rBL, 1
.Lfs_loop:
	CHK(rO)
	movsx	eax, byte ptr [BASE + qO]
	cmp	eax, 0x20
	jg	.Lfs_disp
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	esi, rO
	call	.Lskipws
	mov	rO, eax
	mov	rF, eax
	movsx	eax, byte ptr [BASE + qO]
.Lfs_disp:
	cmp	eax, CH_QUOTE
	je	.Lfs_quote
	cmp	eax, CH_RBRACE
	je	.Lfs_close
	cmp	eax, CH_LBRACE
	jne	1f
	inc	rBL
1:	inc	rO
	jmp	.Lfs_loop
.Lfs_close:
	inc	rO
	dec	rBL
	jnz	.Lfs_loop
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	rF, rO
	jmp	.Lf_loop
.Lfs_quote:
	mov	esi, rO
	call	.Lscanq
	mov	dword ptr [FP + FR_SE], eax
	lea	ecx, [rax + 1]
	CHK(ecx)
	movsx	edx, byte ptr [BASE + rcx]
	cmp	edx, CH_COLON
	je	.Lfs_key
	cmp	edx, 0x20
	jg	.Lfs_value
	mov	esi, ecx
	call	.Lskipws
	mov	ecx, eax
	mov	dword ptr [FP + FR_SN1], ecx
	cmp	byte ptr [BASE + rcx], CH_COLON
	jne	2f
	/* whitespace before colon */
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_SE]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	mov	al, CH_COLON
	call	.Lwrite_byte
	mov	ecx, dword ptr [FP + FR_SN1]
	inc	ecx
	CHK(ecx)
	cmp	byte ptr [BASE + rcx], 0x20
	jg	3f
	mov	esi, ecx
	call	.Lskipws
	mov	ecx, eax
3:	mov	rF, ecx
	mov	rO, ecx
	jmp	.Lfs_loop
2:	mov	eax, dword ptr [FP + FR_SE]
	sub	eax, rO
	cmp	eax, dword ptr [FP + FR_MSL2]
	jge	.Lfs_value
	/* a value followed by whitespace */
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_SE]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	mov	ecx, dword ptr [FP + FR_SN1]
	mov	rF, ecx
	mov	rO, ecx
	jmp	.Lfs_loop
.Lfs_value:                             /* ecx = next offset */
	mov	eax, dword ptr [FP + FR_SE]
	sub	eax, rO
	cmp	eax, dword ptr [FP + FR_MSL2]
	jl	4f
	mov	dword ptr [FP + FR_SN1], ecx
	mov	esi, rO
	mov	edx, rF
	mov	ecx, dword ptr [FP + FR_SE]
	call	.Laddmaxlen
	mov	ecx, dword ptr [FP + FR_SN1]
	mov	rF, ecx
4:	mov	rO, ecx
	jmp	.Lfs_loop
.Lfs_key:                               /* ecx = the colon */
	inc	ecx
	CHK(ecx)
	cmp	byte ptr [BASE + rcx], 0x20
	jle	5f
	mov	rO, ecx
	jmp	.Lfs_loop
5:	/* whitespace after colon, but not before */
	mov	dword ptr [FP + FR_SN1], ecx
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_SE]
	sub	edx, rF
	inc	edx
	call	.Lwrite
	mov	al, CH_COLON
	call	.Lwrite_byte
	mov	esi, dword ptr [FP + FR_SN1]
	call	.Lskipws
	mov	rF, eax
	mov	rO, eax
	jmp	.Lfs_loop

/* ------------------------------------------------------------------------------------------------ */
/* ByteArrayWhitespaceFilter.anonymizeObjectOrArray(..): rO after the bracket, rF the flush offset  */
/* ------------------------------------------------------------------------------------------------ */
.Lfa_entry:
	mov	rBL, 1
.Lfa_loop:
	CHK(rO)
	movsx	eax, byte ptr [BASE + qO]
	cmp	eax, 0x20
	jg	.Lfa_disp
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	esi, rO
	call	.Lskipws
	mov	rO, eax
	mov	rF, eax
	movsx	eax, byte ptr [BASE + qO]
.Lfa_disp:
	cmp	eax, CH_QUOTE
	je	.Lfa_quote
	cmp	eax, CH_COMMA
	je	.Lfa_next
	cmp	eax, CH_RBRACE
	je	.Lfa_close
	cmp	eax, CH_RBRACKET
	je	.Lfa_close
	cmp	eax, CH_LBRACE
	je	.Lfa_open
	cmp	eax, CH_LBRACKET
	je	.Lfa_open
	/* scalar value */
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	ecx, rO
1:	inc	ecx
	CHK(ecx)
	movzx	eax, byte ptr [BASE + rcx]
	cmp	eax, CH_COMMA
	je	2f
	cmp	eax, CH_RBRACE
	je	2f
	cmp	eax, CH_RBRACKET
	je	2f
	jmp	1b
2:	mov	rO, ecx
	mov	rF, ecx
	call	.Lfa_write_anon
	jmp	.Lfa_loop
.Lfa_open:
	inc	rBL
.Lfa_next:
	inc	rO
	jmp	.Lfa_loop
.Lfa_close:
	inc	rO
	dec	rBL
	jnz	.Lfa_loop
	jmp	.Lf_pm_check                /* the closing bracket is flushed later */
.Lfa_quote:
	mov	esi, rO
	call	.Lscanq
	inc	eax                         /* postQuoteIndex */
	mov	dword ptr [FP + FR_SE], eax
	mov	ecx, eax
3:	LDBS(edx, ecx, rcx)
	cmp	edx, 0x20
	jg	4f
	inc	ecx
	jmp	3b
4:	cmp	edx, CH_COLON
	jne	5f
	/* a key */
	lea	eax, [rcx + 1]
	cmp	ecx, dword ptr [FP + FR_SE]
	je	6f
	mov	dword ptr [FP + FR_SN1], eax
	mov	esi, rF
	mov	edx, dword ptr [FP + FR_SE]
	sub	edx, rF
	call	.Lwrite
	mov	al, CH_COLON
	call	.Lwrite_byte
	mov	eax, dword ptr [FP + FR_SN1]
	mov	rF, eax
6:	mov	rO, eax
	jmp	.Lfa_loop
5:	/* a value */
	mov	dword ptr [FP + FR_SN1], ecx
	mov	esi, rF
	mov	edx, rO
	sub	edx, rF
	call	.Lwrite
	mov	ecx, dword ptr [FP + FR_SN1]
	mov	rO, ecx
	mov	rF, ecx
	call	.Lfa_write_anon
	jmp	.Lfa_loop

.Lfa_write_anon:
	mov	rsi, qword ptr [FP + FR_CFG]
	mov	edx, dword ptr [rsi + CFG_ANONLEN]
	mov	rsi, qword ptr [rsi + CFG_ANON]
	inc	dword ptr [FP + FR_ANONS]
	jmp	.Lwrite_mem

/* ByteArrayRangesFilter.skipArray(chars, esi) or skipObject(chars, esi), by the bracket at esi.
   The bytes are told apart by .Lskipclass: most do nothing, also the brackets of the other kind. */
.Lskip_typed:
	mov	eax, esi
	movzx	ecx, byte ptr [BASE + rax]  /* in bounds: checked by the caller */
	lea	rsi, [rip + .Lskipclass]
	movzx	ecx, byte ptr [rsi + rcx]
	mov	byte ptr [FP + FR_SKOPEN], cl /* SC_LBRACKET or SC_LBRACE; the closing one is + 1 */
	mov	edi, 1
	mov	edx, dword ptr [FP + FR_N]
1:	inc	eax
	cmp	eax, edx
	jae	.Lfallback
	movzx	ecx, byte ptr [BASE + rax]
	movzx	ecx, byte ptr [rsi + rcx]
	test	ecx, ecx
	jz	1b
	cmp	ecx, SC_QUOTE
	je	5f
	cmp	ecx, SC_WS
	je	7f
	cmp	ecx, SC_TN
	je	4f
	cmp	ecx, SC_F
	je	6f
	sub	cl, byte ptr [FP + FR_SKOPEN]
	jz	2f
	dec	ecx
	jz	3f
	jmp	1b                          /* the other kind of bracket */
2:	inc	edi
	jmp	1b
3:	dec	edi
	jnz	1b
	inc	eax
	ret
4:	add	eax, 3
	jmp	1b
6:	add	eax, 4
	jmp	1b
5:	push	rdi
	mov	esi, eax
	call	.Lscanq
	pop	rdi
	mov	edx, dword ptr [FP + FR_N]
	lea	rsi, [rip + .Lskipclass]
	jmp	1b
7:	SKIPWS_RUN
	lea	rsi, [rip + .Lskipclass]
	jmp	1b

	.size	jlf_process_fits, .-jlf_process_fits

	.section .rodata
	.p2align 6
/* the class of each byte in the skip loops: whitespace for bytes <= 0x20 (signed, as in Java), 0 for no effect */
.Lskipclass:
	.fill	33, 1, SC_WS                /* 0x00 - 0x20 */
	.byte	0, SC_QUOTE                 /* 0x21, 0x22 */
	.fill	56, 1, 0                    /* 0x23 - 0x5A */
	.byte	SC_LBRACKET, 0, SC_RBRACKET /* 0x5B - 0x5D */
	.fill	8, 1, 0                     /* 0x5E - 0x65 */
	.byte	SC_F                        /* 0x66 f */
	.fill	7, 1, 0                     /* 0x67 - 0x6D */
	.byte	SC_TN                       /* 0x6E n */
	.fill	5, 1, 0                     /* 0x6F - 0x73 */
	.byte	SC_TN                       /* 0x74 t */
	.fill	6, 1, 0                     /* 0x75 - 0x7A */
	.byte	SC_LBRACE, 0, SC_RBRACE     /* 0x7B - 0x7D */
	.fill	2, 1, 0                     /* 0x7E, 0x7F */
	.fill	128, 1, SC_WS               /* 0x80 - 0xFF: negative, <= 0x20 */
.Lskipclass_end:
	.p2align 6
/* bit 0: hex digit, bit 1: second hex digit of an escaped high surrogate (8, 9, A, B, a, b) */
.Lctype:
	.fill	48, 1, 0
	.byte	1, 1, 1, 1, 1, 1, 1, 1      /* 0-7 */
	.byte	3, 3                        /* 8, 9 */
	.fill	7, 1, 0
	.byte	3, 3, 1, 1, 1, 1            /* A-F */
	.fill	26, 1, 0
	.byte	3, 3, 1, 1, 1, 1            /* a-f */
	.fill	153, 1, 0

	.section .note.GNU-stack,"",@progbits
