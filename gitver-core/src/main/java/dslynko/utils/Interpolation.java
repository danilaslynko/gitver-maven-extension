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
        if (obj == null) {
            return new MapBasedValueSource(Map.of());
        }
        if (obj instanceof ValueSource vs) {
            return vs;
        }
        if (obj instanceof Map<?, ?> map) {
            return new MapBasedValueSource(map);
        }
        return new ObjectBasedValueSource(obj);
    }
}
