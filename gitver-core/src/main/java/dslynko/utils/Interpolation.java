package dslynko.utils;

import org.codehaus.plexus.interpolation.InterpolationException;
import org.codehaus.plexus.interpolation.MapBasedValueSource;
import org.codehaus.plexus.interpolation.ObjectBasedValueSource;
import org.codehaus.plexus.interpolation.StringSearchInterpolator;
import org.codehaus.plexus.interpolation.ValueSource;

import java.util.Map;

public class Interpolation {

    public static String interpolate(String input, Object... valueSource) {
        var interpolator = new StringSearchInterpolator();
        for (var vs : valueSource) {
            interpolator.addValueSource(getValueSource(vs));
        }
        try {
            return interpolator.interpolate(input);
        } catch (InterpolationException e) {
            throw new RuntimeException(e);
        }
    }

    public static ValueSource getValueSource(Object obj) {
        return switch (obj) {
            case ValueSource vs -> vs;
            case Map<?,?> map -> new MapBasedValueSource(map);
            case null -> new MapBasedValueSource(Map.of());
            default -> new ObjectBasedValueSource(obj);
        };
    }
}
