package de.adesso.ccr.eval;

import de.adesso.ccr.eval.EvalProperties.EvalProvider;

public interface EvalModelGateway {
    String complete(EvalProvider provider, String model, String system, String user);
}
