package org.kohsuke.github.generator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThrows;

/**
 * Tests references and collections on a small description.
 */
public class VerbGeneratorTest {

    private static final String DESCRIPTION = """
            {"components": {"schemas": {
              "box": {"properties": {"id": {"type": "integer"}}},
              "lid": {"properties": {"id": {"type": "integer"}}},
              "weight": {"properties": {"grams": {"type": "integer"}}}}},
             "paths": {
              "/boxes": {
                "get": {"operationId": "boxes/list", "externalDocs": {"url": "https://docs.example.com/list"},
                  "responses": {"200": {"content": {"application/json": {"schema": {"type": "array",
                    "items": {"$ref": "#/components/schemas/box"}}}}}}},
                "post": {"operationId": "boxes/create", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["name"], "properties": {"name": {"type": "string"}, "size": {"type": "integer"}}}}}},
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}}},
              "/boxes/{id}": {
                "get": {"operationId": "boxes/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/box"}}}}}},
                "delete": {"operationId": "boxes/delete", "responses": {"204": {}}}},
              "/boxes/{id}/lid": {
                "get": {"operationId": "lids/get",
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/lid"}}}}}},
                "delete": {"operationId": "lids/delete", "responses": {"204": {}}}},
              "/boxes/{id}/photo": {
                "get": {"operationId": "boxes/photo", "responses": {"302": {}}}},
              "/boxes/{id}/open": {
                "post": {"operationId": "boxes/open", "responses": {"202": {}}}},
              "/boxes/{id}/weigh": {
                "post": {"operationId": "boxes/weigh", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["scale_name"], "properties": {"scale_name": {"type": "string"},
                      "detailed": {"type": "boolean"}, "labels": {"type": "object"},
                      "owner": {"type": "object", "required": ["name"], "properties": {"name": {"type": "string"},
                        "email": {"type": "string"}}},
                      "marks": {"type": "array", "items": {"type": "object"}}}}}}},
                  "responses": {"200": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/weight"}}}}}}},
              "/boxes/{id}/lids": {
                "get": {"operationId": "lids/list", "responses": {"200": {"content": {"application/json": {"schema": {
                    "properties": {"total_count": {"type": "integer"},
                      "lids": {"type": "array", "items": {"$ref": "#/components/schemas/lid"}}}}}}}}}},
              "/boxes/{id}/lids/{path}": {
                "put": {"operationId": "lids/put", "requestBody": {"content": {"application/json": {"schema": {
                    "required": ["color"], "properties": {"color": {"type": "string"}}}}}},
                  "responses": {"201": {"content": {"application/json": {"schema": {"$ref": "#/components/schemas/lid"}}}}}}}}}
            """;

    private static final String BASE = """
            types:
              GHBox: { doc: "x", schemas: [box], record: BoxRecord, reference: GHBoxReference, address: "a" }
              GHLid: { doc: "x", schemas: [lid], record: LidRecord, reference: GHLidReference, address: "a" }
              GHWeight: { doc: "x", schemas: [weight], record: WeightRecord, fields: { grams: { doc: "Gets it.", returns: "it" } } }
            options:
              GHWeighOptions:
                doc: "x"
                operations: [boxes/weigh]
                required: [scale_name]
                values: { OPTION }
              GHOwnerOptions:
                doc: "x"
                operations: [boxes/weigh]
                path: [owner]
                values: { name: { doc: "x", value: "x" }, email: { doc: "x", value: "x" } }
              GHBoxCreateOptions: { doc: "x", operations: [boxes/create], required: [name] }
            collections:
              GHBoxes:
                doc: "Boxes."
                noun: boxes
                item: GHBox
                list: { operation: boxes/list }
                create: { operation: boxes/create, noun: a box, type: GHBox, params: { PARAMS }
              GHLids:
                doc: "Lids."
                noun: lids
                item: GHLid
                list: { operation: lids/list }
                create: { operation: lids/put, noun: a lid, type: GHLid, LID }
            references:
              GHPhoto: { doc: "x", noun: photo, raw: { operation: boxes/photo, doc: "Reads the photo." } }
              GHLidReference: { doc: "x", noun: lid, type: GHLid, read: lids/get }
              GHBoxReference: { doc: "A box.", noun: box, type: GHBox, READ }
            """
            .replace("LID }", "key: path, params: { color: \"the color\" } }");

    private static final String LABELS = "labels: { doc: \"Adds a label.\", map: true, parts: { key: \"k\", value: \"v\" } }";

    private static final String READ = "read: boxes/get, delete: boxes/delete";

    private static String action(String action, String file) throws IOException {
        return generate(READ + ", actions: { " + action + " }", "name: \"x\"", file).replaceAll("\\s+", " ");
    }

    private static void checkActionFails(String action, String message) {
        assertThat(assertThrows(IllegalStateException.class, () -> action(action, "GHBoxes")).getMessage(),
                containsString(message));
    }

    private static void checkFails(String read, String params, String message) {
        assertThat(assertThrows(IllegalStateException.class, () -> generate(read, params, "GHBoxes")).getMessage(),
                containsString(message));
    }

    private static void checkOptionFails(String option, String message) {
        assertThat(assertThrows(IllegalStateException.class, () -> options(option)).getMessage(),
                containsString(message));
    }

    private static String generate(String read, String params, String file) throws IOException {
        Mapping mapping = Mapping.parse(BASE.replace("OPTION", LABELS)
                .replace("READ", read)
                .replace("PARAMS }", params + (params.contains("}") ? " }" : " } }")));
        OpenApi openApi = new OpenApi(OpenApi.extract(new ObjectMapper().readTree(DESCRIPTION), mapping));
        return new CodeGenerator(openApi, mapping).generate().get(file);
    }

    private static String options(String option) throws IOException {
        Mapping mapping = Mapping
                .parse(BASE.replace("OPTION", option).replace("READ", READ).replace("PARAMS }", "name: \"x\" } }"));
        OpenApi openApi = new OpenApi(OpenApi.extract(new ObjectMapper().readTree(DESCRIPTION), mapping));
        return new CodeGenerator(openApi, mapping).generate().get("GHWeighOptions").replaceAll("\\s+", " ");
    }

    /** GitHub requires some values that it also accepts as null. The library sends those, and the caller need not. */
    @Test
    public void actionWithNulls() throws IOException {
        String weigh = "weigh: { doc: \"x\", operation: boxes/weigh, type: GHWeight, returns: \"x\", nulls: [scale_name] }";
        assertThat(action(weigh, "GHBoxReference"), containsString("new RequestValues().orNull(\"scale_name\")"));
    }

    /** Without a type, an action returns nothing. The answer has to be empty, or the caller would miss it. */
    @Test
    public void actionWithoutAnswer() throws IOException {
        assertThat(action("open: { doc: \"Opens it.\", operation: boxes/open }", "GHBoxReference"),
                containsString("public void open() { endpoint().child(\"open\").post(new RequestValues()); }"));
        checkActionFails("weigh: { doc: \"x\", operation: boxes/weigh }",
                "boxes/weigh returns [weight], so weigh needs a type");
    }

    /** The caller gives some required values and the library sends the others. Null needs an explanation. */
    @Test
    public void actionWithValues() throws IOException {
        String weigh = "weigh: { doc: \"Weighs it.\", operation: boxes/weigh, type: GHWeight, returns: \"the weight\"";
        String params = ", params: { scale_name: \"the scale\" }, sends: { detailed: \"true\" }";
        String code = action(weigh + params + ", options: GHWeighOptions, nullWhen: \"it has none\" }",
                "GHBoxReference");
        assertThat(code, containsString("public GHWeight weigh(String scaleName) {"));
        assertThat(code, containsString("public GHWeight weigh(String scaleName, Consumer<GHWeighOptions> options) {"));
        assertThat(code, containsString(".put(\"scale_name\", scaleName).put(\"detailed\", true)"));
        assertThat(code, containsString("value -> new GHWeight(value)"));
        assertThat(code, containsString("@return the weight, or null if it has none"));
        assertThat(action(weigh + params + " }", "GHBoxReference"),
                containsString("return new GHWeight(endpoint().child(\"weigh\").post(WeightRecord.class, "));

        checkActionFails(weigh + " }", "boxes/weigh requires [scale_name]");
        checkActionFails("lid: { doc: \"x\", operation: lids/put }",
                "lids/put has path /boxes/{id}/lids/{path}, which is not an action of /boxes/{id}");
    }

    /** Each call adds one object to a list. */
    @Test
    public void appendingOption() throws IOException {
        String code = options("marks: { name: mark, doc: \"Adds one.\", append: true, optional: app_id, "
                + "parts: { text: \"t\", \"long app_id\": \"a\" } }");
        assertThat(code, containsString("mark(String text) { return add(\"marks\", Map.of(\"text\", text)); }"));
        assertThat(code,
                containsString("mark(String text, long appId) { return add(\"marks\", Map.of(\"text\", text, "
                        + "\"app_id\", appId)); }"));
    }

    /** Verbs come from operations, and link to GitHub's documentation. */
    @Test
    public void collection() throws IOException {
        String code = generate(READ, "name: \"the name\"", "GHBoxes");
        assertThat(code, containsString("public PagedIterableV2<GHBox> list()"));
        assertThat(code, containsString("public GHBox create(String name)"));
        assertThat(code, containsString("@see <a href=\"https://docs.example.com/list\">"));
    }

    /** With a key, the caller chooses the address of the new object. */
    @Test
    public void createAtAddress() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHLids");
        assertThat(code, containsString("public GHLid create(String path, String color)"));
        assertThat(code, containsString("endpoint.child(path).put(GHLid.class, "));
    }

    /** GitHub puts some lists in an object with the total. They need a class for the page. */
    @Test
    public void listInObject() throws IOException {
        String name = "name: \"x\"";
        assertThat(generate(READ, name, "GHLids"), containsString("public PagedIterableWithTotal<GHLid> list()"));
        assertThat(generate(READ, name, "GHLidPage"), containsString("@JsonProperty(\"lids\") GHLid[] items"));
    }

    /** A mapping that does not fit GitHub's description stops the generator. */
    @Test
    public void mistakesFail() {
        String name = "name: \"x\"";
        checkFails("read: boxes/delete", name, "boxes/delete is delete, not get");
        checkFails("read: boxes/get, delete: lids/delete",
                name,
                "lids/delete has path /boxes/{id}/lid, not /boxes/{id}");
        checkFails("read: lids/get", name, "lids/get returns [lid], not GHBox");
        checkFails("read: boxes/list", name, "boxes/list returns a list of [box], not GHBox");
        checkFails("read: boxes/gett", name, "GitHub has no operation boxes/gett");
        checkFails(READ + ", update: boxes/create", name, "boxes/create is post, not patch");
        checkFails(READ + ", nouns: { all: { to: GHBoxes, doc: \"x\" } }",
                name,
                "/boxes is not below /boxes, so the noun needs an endpoint");
        checkFails(READ, "size: \"x\"", "boxes/create requires [name]");
        checkFails(READ,
                "size: \"x\" }, options: GHBoxCreateOptions",
                "create has [size], but GHBoxCreateOptions requires [name]");
    }

    /** The address of a noun comes from the two paths. */
    @Test
    public void nounAddress() throws IOException {
        String code = generate(READ + ", nouns: { lid: { to: GHLidReference, doc: \"Gets the lid.\" } }",
                "name: \"x\"",
                "GHBoxReference");
        assertThat(code, containsString("return new GHLidReference(root(), endpoint().child(\"lid\"));"));
        assertThat(code, containsString("public void delete()"));
    }

    /** A second noun with the same name differs in the type of its key. */
    @Test
    public void nounWithTwoKeys() throws IOException {
        String noun = ": { to: GHLidReference, doc: \"x\", endpoint: \"e\", ";
        String code = generate(READ + ", nouns: { lid" + noun + "key: \"String color\", value: \"c\" }, lidById" + noun
                + "name: lid, key: \"long id\", value: \"i\" } }", "name: \"x\"", "GHBoxReference");
        assertThat(code, containsString("GHLidReference lid(String color)"));
        assertThat(code, containsString("GHLidReference lid(long id)"));
    }

    /** Some options are objects: with keys that the caller chooses, or with the names that GitHub sets. */
    @Test
    public void objectOptions() throws IOException {
        String map = options(LABELS);
        assertThat(map, containsString("labels(String key, String value) { return putInto(\"labels\", key, value); }"));
        assertThat(options("owner: { doc: \"Sets it.\", parts: { name: \"n\", email: \"e\" } }"),
                containsString("owner(String name, String email) { return put(\"owner\", Map.of(\"name\", name, "
                        + "\"email\", email)); }"));
        assertThat(
                assertThrows(IllegalStateException.class,
                        () -> options("labels: { doc: \"x\", map: true, parts: { key: \"k\" } }")).getMessage(),
                containsString("labels needs texts for key and value"));
    }

    /** An object in the body has options of its own. What GitHub requires in it needs a default. */
    @Test
    public void optionsInOptions() throws IOException {
        String owner = "owner: { doc: \"Sets it.\", options: GHOwnerOptions";
        assertThat(options(owner + ", defaults: { name: \"\\\"me\\\"\" } }"),
                containsString("owner(Consumer<GHOwnerOptions> options) { return put(\"owner\", "
                        + "GHOptions.fill(new GHOwnerOptions(), options).snapshotWith(Map.of(\"name\", \"me\")));"));
        checkOptionFails(owner + " }", "owner requires [name], so it needs a default for each");
        checkOptionFails("owner: { doc: \"x\", options: GHNothing }", "the mapping has no options GHNothing");
        checkOptionFails("labels: { doc: \"x\", options: GHOwnerOptions }",
                "labels has only [], which does not fit GHOwnerOptions");
    }

    /** Some addresses have only bytes, so there is no object to read. */
    @Test
    public void rawOnly() throws IOException {
        String code = generate(READ, "name: \"x\"", "GHPhoto");
        assertThat(code, containsString("public <T> T readRaw(InputStreamFunction<T> reader)"));
        assertThat(code, not(containsString(" read()")));
    }

    /** Items of one list can have several types, and the values that nobody listed have one too. */
    @Test
    public void subtypes() throws IOException {
        String yaml = """
                types:
                  GHThing:
                    { doc: "x", schemas: [box], record: ThingRecord, reference: GHReference, address: "null",
                      subtypes: { property: kind, other: GHPlain, types: { GHPlain: [plain, simple], GHBoth: [both] } } }
                  GHPlain: { doc: "x", schemas: [box], record: PlainRecord, summary: GHThing }
                  GHBoth:
                    { doc: "x", schemas: [box], record: BothRecord, summary: GHPlain,
                      wraps: { lid: { type: GHThing, doc: "Gets it.", returns: "it" } } }
                """;
        Mapping mapping = Mapping.parse(yaml);
        Map<String, String> files = new CodeGenerator(
                new OpenApi(OpenApi.extract(new ObjectMapper().readTree(DESCRIPTION), mapping)),
                mapping).generate();
        String thing = files.get("GHThing").replaceAll("\\s+", " ");
        assertThat(thing, containsString("property = \"kind\", visible = true, defaultImpl = GHPlain.class"));
        assertThat(thing, containsString("@JsonSubTypes.Type(value = GHPlain.class, names = {\"plain\", \"simple\"})"));
        assertThat(files.get("GHBoth"), containsString("class GHBoth extends GHPlain"));
        assertThat(files.get("GHBoth"), containsString("return new GHThing(root(), data.lid());"));
        assertThat(files.get("BothRecord"), containsString("@JsonUnwrapped ThingRecord lid"));
    }
}
