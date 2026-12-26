package dslynko.config;

import lombok.Data;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
public class SessionConfig {

    private boolean release;
    private String branch;
}
