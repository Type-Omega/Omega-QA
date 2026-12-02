package com.typeomega.qa.staged;

import com.google.gson.JsonObject;

/** One line of the plan written by the pack's {@code tools/staged_plan.py}, and what happened to it. */
final class StagedStep {

    final String kind;
    final String recipe;
    final String machine;
    final String forToken;
    String result = "pending";
    String detail = "";

    StagedStep(JsonObject json) {
        kind = json.get("kind").getAsString();
        recipe = json.has("recipe") && !json.get("recipe").isJsonNull() ? json.get("recipe").getAsString() : null;
        machine = json.has("machine") && !json.get("machine").isJsonNull() ? json.get("machine").getAsString() : null;
        forToken = json.has("for") ? json.get("for").getAsString() : "";
    }

    void pass(String why) {
        result = "pass";
        detail = why;
    }

    void fail(String why) {
        result = "fail";
        detail = why;
    }

    void skip(String why) {
        result = "skip";
        detail = why;
    }

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("kind", kind);
        if (recipe != null) o.addProperty("recipe", recipe);
        if (machine != null) o.addProperty("machine", machine);
        o.addProperty("for", forToken);
        o.addProperty("result", result);
        o.addProperty("detail", detail);
        return o;
    }
}
