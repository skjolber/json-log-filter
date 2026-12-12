# path
Configuration for per-path JSON filtering for request and/or responses.

Build the filters from properties with `RequestResponseJsonFilterFactory`:

```
JsonFiltersProperties properties = new JsonFiltersProperties();
// your code here: the paths (a matcher, which is a prefix of the path, and filter properties for requests and responses),
// the replacements, and the processing of requests and of responses (max size and whitespace strategy)

RequestResponseJsonFilter requestResponseJsonFilter = new RequestResponseJsonFilterFactory(new DefaultJsonFilterPathMatcherFactory())
        .requestResponseJsonFilter(properties);
```

or from your own matchers:

```
List<JsonFilterPathMatcher> requests = new ArrayList<>();
// your code here
List<JsonFilterPathMatcher> responses = new ArrayList<>();
// your code here

RequestResponseJsonFilter requestResponseJsonFilter = new RequestResponseJsonFilter(requests, responses);
```

Upon request, get the path and the size of the body:

```
String path = ...;
int size = ...;

JsonFilter requestFilter = requestResponseJsonFilter.getRequestFilter(path, true, size);

// your code here
```

where `true` asks for a validating (Jackson) filter, for a body which is not known to be valid JSON, such as one from a client. The first
path which matches is used (`null` if none does), and the size decides whether the filter has a max size: only a body over the max size
gets one.

Then for the response:

```
JsonFilter responseFilter = requestResponseJsonFilter.getResponseFilter(path, false, size);

// your code here
```

where `false` asks for a non-validating (core) filter, for a body which is known to be valid JSON, such as one the service wrote itself.

## Whitespace
The whitespace strategy (`WhitespaceStrategy`) of the requests or the responses says when to remove whitespace:

 * `NEVER`: do not remove whitespace (the default for responses).
 * `ALWAYS`: remove whitespace.
 * `ON_DEMAND`: remove whitespace only from a body over the max size, so that more of it fits (the default for requests); without a
   max size, the same as `NEVER`.

When whitespace is not to be removed, the non-validating (core) filters keep it, and so do the validating (Jackson) filters which only
validate: no anonymize, prune or max string length, and a body within the max size. The other validating filters write the body with
Jackson's generator, which removes whitespace whatever the strategy.
