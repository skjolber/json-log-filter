module com.github.skjolber.jsonfilter.base {
	requires transitive com.github.skjolber.jsonfilter;
	
	exports com.github.skjolber.jsonfilter.base;
	exports com.github.skjolber.jsonfilter.base.path;
	exports com.github.skjolber.jsonfilter.base.path.any to com.github.skjolber.jsonfilter.core, com.github.skjolber.jsonfilter.jackson;

}
