package com.github.skjolber.jsonfilter.path.properties;

public class ProcessingProperties {

	protected boolean validate;
	protected WhitespaceStrategy whitespaceStrategy;
	protected int maxSize = -1;

	public ProcessingProperties() {
	}
	
	public ProcessingProperties(boolean validate, WhitespaceStrategy strategy) {
		super();
		this.validate = validate;
		this.whitespaceStrategy = strategy;
	}

	public WhitespaceStrategy getWhitespaceStrategy() {
		return whitespaceStrategy;
	}
	
	public void setWhitespaceStrategy(WhitespaceStrategy strategy) {
		this.whitespaceStrategy = strategy;
	}
	
	/**
	 * Whether documents should be validated. This is only a setting for the caller to read: it is not applied by
	 * {@link com.github.skjolber.jsonfilter.path.RequestResponseJsonFilterFactory}. Pass it to
	 * {@link com.github.skjolber.jsonfilter.path.RequestResponseJsonFilter#getRequestFilter(String, boolean, int)} or
	 * {@link com.github.skjolber.jsonfilter.path.RequestResponseJsonFilter#getResponseFilter(String, boolean, int)}.
	 *
	 * @param validate true if documents should be validated
	 */

	public void setValidate(boolean validate) {
		this.validate = validate;
	}
	
	public boolean isValidate() {
		return validate;
	}
	
	public void setMaxSize(int maxSize) {
		this.maxSize = maxSize;
	}
	
	public int getMaxSize() {
		return maxSize;
	}

	public boolean hasMaxSize() {
		return maxSize != -1;
	}

	public boolean hasWhitespaceStrategy() {
		return whitespaceStrategy != null;
	}
}
