# Logging guide
Tips and tricks for logging.

The end result should be a valid JSON log statement with intact tracing headers, which is small enough to fit within the constraints of the log accumulation tool.

## Request-response logging
Technically a full JSON parser should be used to validate the JSON syntax of documents from external parties. This is however more costly, and strictly overkill for a lot of situations:

 * use of an API gateway or proxy which validates JSON syntax
 * clients known to produce valid JSON
   * trusted external clients (i.e. authenticated)
   * internal clients
 * responses known to be valid JSON
 * API walls between tracing info and request/response body and/or headers.

## Untrusted JSON post-processing
Performing two additional operations might be necessary:

 * validate document syntax (as JSON)
   * for raw inlining of JSON from untrusted sources in log statements
 * removing linebreaks (and possibly all extra whitespace)
   * for `one line per log-statement`, typically for console- and/or file logging

For a typical REST service, the above operations might be necessary for the (untrusted) incoming request payload, but not the (trusted) outgoing response payload. 

Note that
  
 * the `Jackson`-based processors in this project do both of these automatically, and 
 * most frameworks do databinding and/or schema-validation, so at some point the incoming request is known to be valid JSON. An ideal implementation takes advantage of this, logging as text if the
   databinding fails, otherwise logging as (filtered) JSON.

## Recipes
The library filters one JSON document at a time; these recipes call it where the JSON is logged. In all of them:

 * create the filter once and reuse it, filters are thread-safe
 * `process` returns `null` for a document which could not be filtered, for example because it is not JSON; do not log the unfiltered content then
 * use the `core` filters (`DefaultJsonLogFilterBuilder`) for JSON your own service wrote, and the `jackson` filters (`JacksonJsonLogFilterBuilder`) for JSON from clients and other services
 * the `jackson` filters validate the document, but with a max size only as far as they read: filtering stops when the output is full, the rest of the document is not validated, and the
   output is still valid JSON

### Any logging framework
The filtered document is a `String` (or `byte[]`), so it can be logged as part of the message with any framework:

```java
JsonFilter filter = DefaultJsonLogFilterBuilder.anonymizeKeys("password", "ssn", "token");

String filtered = filter.process(json);
if(filtered != null) {
    logger.info("Order received: {}", filtered);
}
```

### Logback with logstash-logback-encoder
With JSON log output from [logstash-logback-encoder](https://github.com/logfellow/logstash-logback-encoder), add the filtered document as a JSON field of the log statement, with
`StructuredArguments.raw` (or `Markers.appendRaw`):

```java
import static net.logstash.logback.argument.StructuredArguments.raw;

// thread-safe: create once
private static final JsonFilter FILTER = DefaultJsonLogFilterBuilder.newBuilder()
        .withAnonymizeKeys("password", "ssn", "token")
        .withMaxStringLength(256)
        .withMaxSize(64 * 1024)
        .build();

public void log(String json) {
    String filtered = FILTER.process(json);
    if(filtered != null) {
        // the filtered document becomes the JSON field "body" of the log statement
        logger.info("Order received {}", raw("body", filtered));
    } else {
        // not JSON: do not log the content
        logger.info("Order received, with a body of {} characters which could not be filtered", json.length());
    }
}
```

The raw value is written into the log statement as it is, so it must be valid JSON: use a `jackson` filter if the document comes from an untrusted party.

### Logbook
For HTTP request and response logging with [Logbook](https://github.com/zalando/logbook), filter the bodies in a `BodyFilter`, merged with Logbook's default body filter:

```java
// bodies from clients and other services: the Jackson filters validate the document. With a max size, filtering
// stops when the output is full, and the rest of the document is not read, so not validated
JsonFilter filter = JacksonJsonLogFilterBuilder.newBuilder()
        .withAnonymizeKeys("password", "ssn", "token")
        .withMaxStringLength(256)
        .withMaxSize(64 * 1024)
        .build();

BodyFilter jsonFilter = (contentType, body) -> {
    if(contentType == null || !contentType.contains("json") || body.isEmpty()) {
        return body;
    }
    String filtered = filter.process(body);
    // not valid JSON: do not log the content
    return filtered != null ? filtered : "\"[invalid JSON, " + body.length() + " characters]\"";
};

// setting a body filter replaces Logbook's default, which masks OAuth credentials in form-encoded requests: keep it
BodyFilter bodyFilter = BodyFilter.merge(BodyFilters.defaultValue(), jsonFilter);

return Logbook.builder()
        .bodyFilter(bodyFilter)
        .build();
```

With Spring Boot, declare the merged `BodyFilter` as a bean instead of building the `Logbook`.

### Spring request and response logging
Without Logbook, a servlet filter can log the bodies: a validating filter for the request, which a client wrote, and a core filter for the response, which the service wrote. This one logs the
bodies as JSON fields with logstash-logback-encoder, and assumes UTF-8.

It holds the whole response body in memory, and writes it to the client only when the request is done. So limit it to endpoints with small JSON bodies, as `shouldNotFilter` does here: it
is not for downloads, streams or server-sent events.

```java
public class JsonBodyLoggingFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(JsonBodyLoggingFilter.class);

    private static final int MAX_BODY_SIZE = 64 * 1024;

    // request bodies come from clients: the Jackson filter validates the document
    private final JsonFilter requestFilter = JacksonJsonLogFilterBuilder.newBuilder()
            .withAnonymizeKeys("password", "ssn", "token")
            .withMaxStringLength(256)
            .build();

    // response bodies are written by this service, so they are valid JSON: the core filter is enough
    private final JsonFilter responseFilter = DefaultJsonLogFilterBuilder.newBuilder()
            .withAnonymizeKeys("password", "ssn", "token")
            .withMaxStringLength(256)
            .withMaxSize(MAX_BODY_SIZE)
            .build();

    // the whole response body is held in memory until the request is done: only for endpoints with small JSON
    // bodies, not for downloads, streams or server-sent events
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/orders");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        // a request body over the limit is cut, is then not valid JSON, and its content is not logged
        ContentCachingRequestWrapper cachedRequest = new ContentCachingRequestWrapper(request, MAX_BODY_SIZE);
        ContentCachingResponseWrapper cachedResponse = new ContentCachingResponseWrapper(response);
        try {
            chain.doFilter(cachedRequest, cachedResponse);
        } finally {
            log("Request", request.getContentType(), cachedRequest.getContentAsByteArray(), requestFilter);
            log("Response", cachedResponse.getContentType(), cachedResponse.getContentAsByteArray(), responseFilter);
            cachedResponse.copyBodyToResponse();
        }
    }

    private static void log(String direction, String contentType, byte[] body, JsonFilter filter) {
        if(body.length == 0 || contentType == null || !contentType.contains("json")) {
            return;
        }
        byte[] filtered = filter.process(body);
        if(filtered != null) {
            logger.info("{} {}", direction, raw("body", new String(filtered, StandardCharsets.UTF_8)));
        } else {
            // not valid JSON: do not log the content
            logger.info("{} with a body of {} bytes which could not be filtered", direction, body.length);
        }
    }
}
```

Register it as a bean (for example `@Component`). For a filter per request path, see the [path](impl/path) module.

### Logs read by an AI agent (MCP server)
A tool which lets an AI agent read logs, for example in an [MCP](https://modelcontextprotocol.io) server, sends what it returns to a model, and often to an external service. Filter the
log entries in the tool, before they are returned, so that nothing unfiltered leaves the server whatever the agent asks for. Limiting the string length and the size also keeps the
result small.

A log service such as Google Cloud Logging (Stackdriver) answers a query with a JSON document of log entries. That document is valid JSON, so filter it as a whole with a `core` filter:

```java
public class LogRedactor {

    // the response of the log service is valid JSON: the core filter is enough
    private final JsonFilter filter = DefaultJsonLogFilterBuilder.newBuilder()
            .withAnonymizeKeys("name", "email", "ssn", "password", "token")
            // free text can contain anything, and is only found by its field name: remove it
            .withPruneKeys("textPayload", "message", "requestBody", "responseBody")
            .withMaxStringLength(256)
            .withMaxSize(64 * 1024)
            .build();

    /** The text of a tool result: the filtered response of the log service. */
    public String redact(String response) {
        String filtered = filter.process(response);
        // null: the response could not be filtered, so do not return it
        return filtered != null ? filtered : "{\"error\":\"The log entries could not be filtered\"}";
    }
}
```

Return the text from the tool's handler in place of the response. Note that

 * only the configured field names are anonymized. The filters select by field name or path, not by content: a name or a secret within the text of a message is not found, also not in
   the part which is left of a truncated string. So prune free-text fields, as the example does for `textPayload` and `message`.
 * a list of field names to anonymize misses a field nobody thought of. Where the log format allows it, return only the fields which are known to be safe.
 * this is a second layer: also filter when the logs are written, as other tools and people read them too.
 * a tool which reads log files itself gets lines which are not all JSON: filter each line with a `jackson` filter then, and leave out the lines for which `process` returns `null`.
