package cn.insurance.portal;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import java.util.Map;

/** Boundary for upstream protocols, with an explicitly enabled local test stub. */
@Component
public class UnderwritingGateway {
    private final boolean mock;

    public UnderwritingGateway(@Value("${app.demo-enabled:false}") boolean demo,
                               @Value("${app.mock-upstream-enabled:false}") boolean mock) {
        this.mock = demo && mock;
    }

    public static class NotConfigured extends RuntimeException { }
    /** Only use when upstream has definitively rejected the request without creating a payment. */
    public static class Rejected extends RuntimeException { }

    /** The implementation must validate upstream authenticity and return only persistable response fields. */
    public Map<String,Object> submit(String orderId, Map<String,Object> application, String verificationCode) {
        if (!mock) throw new NotConfigured();
        return Map.of("cashierUrl", "/m/order/payment-success?orderId=" + orderId, "mock", true, "reference", "mock-" + orderId);
    }

    public void sendCode(String orderId, String mobile) { if (!mock) throw new NotConfigured(); }

    public boolean isMockEnabled() { return mock; }

    /** Verify with the upstream service; return only on confirmed success. */
    public void verifyCode(String orderId, String mobile, String verificationCode) {
        if (!mock) throw new NotConfigured();
        if (!"123456".equals(verificationCode)) throw new VerificationRejected();
    }

    /** The upstream service definitively rejected the verification code. */
    public static class VerificationRejected extends RuntimeException { }
}
