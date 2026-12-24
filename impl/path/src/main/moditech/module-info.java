module com.github.skjolber.jsonfilter.path {
	requires transitive com.github.skjolber.jsonfilter;
	requires com.github.skjolber.jsonfilter.base;
	requires com.github.skjolber.jsonfilter.jackson;
	requires com.github.skjolber.jsonfilter.core;

	exports com.github.skjolber.jsonfilter.path;
	exports com.github.skjolber.jsonfilter.path.matcher;
	exports com.github.skjolber.jsonfilter.path.properties;
}
