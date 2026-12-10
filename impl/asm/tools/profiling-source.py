#!/usr/bin/env python3
# profiling-source.py <jsonlogfilter.S> <out.S>
# A copy of the assembly with a local function symbol (p_<name>) at each subroutine and loop label, so that perf can attribute samples
# to them (.L labels are not symbols). The instructions are unchanged. The sizes of the entry points are dropped, else perf attributes
# everything to them.
import re, sys
src, dst = sys.argv[1], sys.argv[2]
labels = ['.Lloop', '.Lm_quote', '.Lm_key', '.Lm_filtered', '.Lsk_entry', '.Lan_entry', '.Lafter', '.Ldone', '.Lwrite', '.Lwrite_mem',
	'.Lwrite_byte', '.Lcopy', '.Lskipws', '.Lscanq', '.Lscan_unq', '.Lskip_oa', '.Lconstrain', '.Lmatchpath', '.Lanymatch', '.Lm2l',
	'.Lhascontent', '.Laddmaxlen', '.Ldigits', '.Lwrite_int', '.Lalign', '.Lf_loop', '.Lf_quote', '.Lf_key', '.Lfs_entry', '.Lfa_entry',
	'.Lskip_typed']
s = open(src).read()
for l in labels:
	old = '\n' + l + ':'
	if s.count(old) != 1:
		print('no label ' + l, file=sys.stderr)
		continue
	name = 'p_' + l[2:]
	s = s.replace(old, '\n\t.type ' + name + ', @function\n' + name + ':\n' + l + ':')
s = re.sub(r'\n\t\.size\tjlf_process_(max_size|fits), \.-jlf_process_(max_size|fits)\n', '\n', s)
open(dst, 'w').write(s)
