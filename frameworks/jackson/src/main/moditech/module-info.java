module com.github.skjolber.jsonfilter.jackson {
	exports com.github.skjolber.jsonfilter.jackson;

	requires tools.jackson.core;
	requires transitive com.github.skjolber.jsonfilter;
	requires com.github.skjolber.jsonfilter.base;
	requires org.apache.commons.io;

	provides com.github.skjolber.jsonfilter.JsonFilterFactory with
	com.github.skjolber.jsonfilter.jackson.JacksonJsonFilterFactory;
}
