package com.github.skjolber.jsonfilter.asm;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.github.skjolber.jsonfilter.base.AbstractPathJsonFilter.FilterType;
import com.github.skjolber.jsonfilter.base.path.EndPathItem;
import com.github.skjolber.jsonfilter.base.path.MultiPathItem;
import com.github.skjolber.jsonfilter.base.path.PathItem;
import com.github.skjolber.jsonfilter.base.path.SinglePathItem;
import com.github.skjolber.jsonfilter.base.path.StarMultiPathItem;
import com.github.skjolber.jsonfilter.base.path.StarPathItem;
import com.github.skjolber.jsonfilter.base.path.any.AnyPathFilters;

/**
 * Immutable native copy of a filter's settings: messages, the path tree and the any-path names.
 * The layout must match the CFG_, PN_, KE_ and AE_ constants in jsonlogfilter.S.
 * <br>
 * The path tree is read via reflection, so that the native tables are built from the very objects the
 * Java filter uses.
 */

final class NativeConfig {

	// config
	static final int CFG_MSL2 = 0;
	static final int CFG_ANYN = 4;
	static final int CFG_PRUNE = 8;
	static final int CFG_PRUNELEN = 16;
	static final int CFG_ANONLEN = 20;
	static final int CFG_ANON = 24;
	static final int CFG_TRUNC = 32;
	static final int CFG_TRUNCLEN = 40;
	static final int CFG_ANYENC = 44;
	static final int CFG_ROOT = 48;
	static final int CFG_ANY = 56;
	static final int CFG_FIRST = 64;
	static final int CFG_SIZE = CFG_FIRST + 256;

	// path node
	static final int PN_TYPE = 0;
	static final int PN_LEVEL = 4;
	static final int PN_PARENT = 8;
	static final int PN_NEXT = 16;
	static final int PN_KEYS = 24;
	static final int PN_COUNT = 32;
	static final int PN_FTYPE = 36;
	static final int PN_SIZE = 40;

	// path node key entry
	static final int KE_PTR = 0;
	static final int KE_LEN = 8;
	static final int KE_NEXT = 16;
	static final int KE_SIZE = 24;

	// any path entry
	static final int AE_PTR = 0;
	static final int AE_LEN = 8;
	static final int AE_TYPE = 12;
	static final int AE_SIZE = 16;

	static final int T_SINGLE = 1;
	static final int T_MULTI = 2;
	static final int T_STAR = 3;
	static final int T_STARMULTI = 4;
	static final int T_END = 5;

	private static final Field PATH_ITEM_PARENT = field(PathItem.class, "parent");
	private static final Field SINGLE_NEXT = field(SinglePathItem.class, "next");
	private static final Field MULTI_NAMES = field(MultiPathItem.class, "fieldNameBytes");
	private static final Field MULTI_NEXT = field(MultiPathItem.class, "next");
	private static final Field STAR_NEXT = field(StarPathItem.class, "next");
	private static final Field STAR_MULTI_ANY = field(StarMultiPathItem.class, "any");
	private static final Field ANY_NAMES = field(AnyPathFilters.class, "names");

	private static Field field(Class<?> c, String name) {
		try {
			Field f = c.getDeclaredField(name);
			f.setAccessible(true);
			return f;
		} catch(Exception e) {
			throw new IllegalStateException(e);
		}
	}

	static int filterType(FilterType type) {
		if(type == null) {
			return 0;
		}
		switch(type) {
			case ANON: return 1;
			case PRUNE: return 2;
			case DELETE: return 3;
			default: throw new IllegalArgumentException();
		}
	}

	/** Bump allocator over one segment. */
	private static final class Builder {
		private final MemorySegment segment;
		private long position;

		Builder(long size) {
			// freed when the filter holding the segment is no longer reachable
			this.segment = Arena.ofAuto().allocate(size, 16);
		}

		long allocate(long size) {
			long offset = position;
			position += (size + 7) & ~7L;
			return offset;
		}

		long bytes(byte[] value) {
			long offset = allocate(Math.max(1, value.length));
			MemorySegment.copy(value, 0, segment, JAVA_BYTE, offset, value.length);
			return offset;
		}

		long address(long offset) {
			return segment.address() + offset;
		}
	}

	static MemorySegment create(int maxStringLength, byte[] pruneMessage, byte[] anonymizeMessage, byte[] truncateMessage, PathItem root, AnyPathFilters anyPathFilters)
			throws ReflectiveOperationException {
		// collect the path items, parents before children
		List<PathItem> items = new ArrayList<>();
		Map<PathItem, Integer> index = new IdentityHashMap<>();
		collect(root, items, index);

		long size = CFG_SIZE;
		for(PathItem item : items) {
			size += PN_SIZE;
			byte[][] names = names(item);
			if(names != null) {
				size += names.length * (long)KE_SIZE;
				for(byte[] name : names) {
					size += name.length + 8;
				}
			}
		}
		Map<String, FilterType> any = null;
		if(anyPathFilters != null) {
			@SuppressWarnings("unchecked")
			Map<String, FilterType> names = (Map<String, FilterType>)ANY_NAMES.get(anyPathFilters);
			any = names;
			for(String name : any.keySet()) {
				size += AE_SIZE + name.getBytes(StandardCharsets.UTF_8).length + 8;
			}
		}
		size += pruneMessage.length + anonymizeMessage.length + truncateMessage.length + 3 * 8;

		Builder builder = new Builder(size);
		MemorySegment segment = builder.segment;
		long config = builder.allocate(CFG_SIZE);

		long prune = builder.bytes(pruneMessage);
		long anon = builder.bytes(anonymizeMessage);
		long trunc = builder.bytes(truncateMessage);

		segment.set(JAVA_INT, config + CFG_MSL2, maxStringLength + 2); // int arithmetic, like in Java
		segment.set(JAVA_LONG, config + CFG_PRUNE, builder.address(prune));
		segment.set(JAVA_INT, config + CFG_PRUNELEN, pruneMessage.length);
		segment.set(JAVA_LONG, config + CFG_ANON, builder.address(anon));
		segment.set(JAVA_INT, config + CFG_ANONLEN, anonymizeMessage.length);
		segment.set(JAVA_LONG, config + CFG_TRUNC, builder.address(trunc));
		segment.set(JAVA_INT, config + CFG_TRUNCLEN, truncateMessage.length);

		// path nodes
		long[] nodes = new long[items.size()];
		for(int i = 0; i < nodes.length; i++) {
			nodes[i] = builder.allocate(PN_SIZE);
		}
		for(int i = 0; i < nodes.length; i++) {
			PathItem item = items.get(i);
			long node = nodes[i];
			segment.set(JAVA_INT, node + PN_LEVEL, item.getLevel());
			PathItem parent = (PathItem)PATH_ITEM_PARENT.get(item);
			segment.set(JAVA_LONG, node + PN_PARENT, parent != null ? builder.address(nodes[index.get(parent)]) : 0L);

			int type;
			PathItem[] next;
			PathItem singleNext = null;
			if(item instanceof EndPathItem) {
				type = T_END;
				next = null;
				segment.set(JAVA_INT, node + PN_FTYPE, filterType(((EndPathItem)item).filterType));
			} else if(item instanceof SinglePathItem) {
				type = T_SINGLE;
				next = new PathItem[] {(PathItem)SINGLE_NEXT.get(item)};
			} else if(item instanceof MultiPathItem) {
				type = T_MULTI;
				next = (PathItem[])MULTI_NEXT.get(item);
			} else if(item instanceof StarMultiPathItem) {
				type = T_STARMULTI;
				next = ((StarMultiPathItem)item).next;
				singleNext = (PathItem)STAR_MULTI_ANY.get(item);
			} else if(item instanceof StarPathItem) {
				type = T_STAR;
				next = null;
				singleNext = (PathItem)STAR_NEXT.get(item);
			} else {
				throw new IllegalArgumentException("Unsupported path item " + item.getClass().getName());
			}
			segment.set(JAVA_INT, node + PN_TYPE, type);
			if(singleNext != null) {
				segment.set(JAVA_LONG, node + PN_NEXT, builder.address(nodes[index.get(singleNext)]));
			}
			byte[][] names = names(item);
			if(names != null) {
				long keys = builder.allocate(names.length * (long)KE_SIZE);
				for(int k = 0; k < names.length; k++) {
					long key = keys + k * (long)KE_SIZE;
					segment.set(JAVA_LONG, key + KE_PTR, builder.address(builder.bytes(names[k])));
					segment.set(JAVA_INT, key + KE_LEN, names[k].length);
					segment.set(JAVA_LONG, key + KE_NEXT, builder.address(nodes[index.get(next[k])]));
				}
				segment.set(JAVA_LONG, node + PN_KEYS, builder.address(keys));
				segment.set(JAVA_INT, node + PN_COUNT, names.length);
			}
		}
		segment.set(JAVA_LONG, config + CFG_ROOT, builder.address(nodes[0]));

		// any path names: one entry per name, so that the first match is the match
		if(any != null && !any.isEmpty()) {
			long entries = builder.allocate(any.size() * (long)AE_SIZE);
			int maxLength = 0;
			int i = 0;
			for(Map.Entry<String, FilterType> entry : any.entrySet()) {
				byte[] name = entry.getKey().getBytes(StandardCharsets.UTF_8);
				long e = entries + i * (long)AE_SIZE;
				segment.set(JAVA_LONG, e + AE_PTR, builder.address(builder.bytes(name)));
				segment.set(JAVA_INT, e + AE_LEN, name.length);
				segment.set(JAVA_INT, e + AE_TYPE, filterType(entry.getValue()));

				// see AnyPathFilters.getFirsts(..): an empty name is filed under 0
				int first = name.length > 0 ? name[0] & 0xFF : 0;
				segment.set(JAVA_BYTE, config + CFG_FIRST + first, (byte)1);

				maxLength = Math.max(maxLength, name.length);
				i++;
			}
			segment.set(JAVA_INT, config + CFG_ANYN, any.size());
			segment.set(JAVA_LONG, config + CFG_ANY, builder.address(entries));
			// the length of AnyPathFilters.encodingFiltersBytes
			segment.set(JAVA_INT, config + CFG_ANYENC, maxLength + 2);
		}

		if(builder.position > segment.byteSize()) {
			throw new IllegalStateException();
		}
		return segment.asSlice(config, CFG_SIZE);
	}

	private static byte[][] names(PathItem item) throws ReflectiveOperationException {
		if(item instanceof SinglePathItem) {
			return new byte[][] {((SinglePathItem)item).fieldNameBytes};
		}
		if(item instanceof MultiPathItem) {
			return (byte[][])MULTI_NAMES.get(item);
		}
		if(item instanceof StarMultiPathItem) {
			return ((StarMultiPathItem)item).fieldNameBytes;
		}
		return null;
	}

	private static void collect(PathItem item, List<PathItem> items, Map<PathItem, Integer> index) throws ReflectiveOperationException {
		if(item == null || index.containsKey(item)) {
			return;
		}
		index.put(item, items.size());
		items.add(item);
		if(item instanceof SinglePathItem) {
			collect((PathItem)SINGLE_NEXT.get(item), items, index);
		} else if(item instanceof MultiPathItem) {
			for(PathItem next : (PathItem[])MULTI_NEXT.get(item)) {
				collect(next, items, index);
			}
		} else if(item instanceof StarMultiPathItem) {
			for(PathItem next : ((StarMultiPathItem)item).next) {
				collect(next, items, index);
			}
			collect((PathItem)STAR_MULTI_ANY.get(item), items, index);
		} else if(item instanceof StarPathItem) {
			collect((PathItem)STAR_NEXT.get(item), items, index);
		}
	}
}
