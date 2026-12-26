package dslynko.config.xml;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

public class EmptyFieldToTrueDeserializer extends JsonDeserializer<Boolean> {

    @Override
    public Boolean deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) throws IOException {
        var str = jsonParser.getValueAsString();
        if (str == null)
            return null;

        return "true".equalsIgnoreCase(str) || str.isEmpty();
    }
}
