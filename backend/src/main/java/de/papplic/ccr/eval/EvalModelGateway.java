package de.papplic.ccr.eval;

import de.papplic.ccr.eval.EvalProperties.EvalProvider;

public interface EvalModelGateway {
    String complete(EvalProvider provider, String model, String system, String user);
}
