package cn.insurance.portal;

import cn.insurance.portal.service.OrderService;
import cn.insurance.portal.service.ProductService;
import cn.insurance.portal.service.PolicyService;
import cn.insurance.portal.service.OrderAccess;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/** 投保门户 HTTP 入口：只做参数绑定与会话透传，业务逻辑在 service 层，SQL 在 dao 层。 */
@RestController
@RequestMapping("/api/v1")
public class PortalController {
    private final ProductService productService;
    private final OrderService orderService;
    private final PolicyService policyService;
    private final OrderAccess access;

    public PortalController(ProductService productService, OrderService orderService, PolicyService policyService, OrderAccess access) {
        this.productService = productService;
        this.orderService = orderService;
        this.policyService = policyService;
        this.access = access;
    }

    @GetMapping("/products/{id}")
    public Map<String,Object> getProduct(@PathVariable String id, @RequestParam String type) {
        return productService.getProduct(id, type);
    }

    //产品首页初始化接口
    @PostMapping("/link-sessions")
    public Map<String,Object> link(@RequestBody Map<String,Object> body, HttpSession session) {
        return orderService.link(body, session);
    }

    @PostMapping("/link-sessions/policy-verification-codes")
    public Map<String,Object> sendPolicyCode(HttpSession session) { return orderService.sendPolicyCode(session); }

    @PostMapping("/link-sessions/policy-verification")
    public Map<String,Object> verifyPolicy(@RequestBody Map<String,Object> body, HttpSession session) { return orderService.verifyPolicyCode(body, session); }

    //订单创建接口
    @PostMapping("/orders")
    public Map<String,Object> create(@RequestBody Map<String,Object> body, HttpSession session) {
        return orderService.create(body, session);
    }
    //订单关联数据查询
    @GetMapping("/orders/{id}/application")
    public Map<String,Object> application(@PathVariable String id, @RequestParam(required=false) String contractNo) {
        return orderService.application(access.internalId(id), contractNo);
    }

    @PutMapping("/orders/{id}/application")
    public Map<String,Object> save(@PathVariable String id, @RequestBody Map<String,Object> body, @RequestParam(required=false) String contractNo) {
        return orderService.save(access.internalId(id), body, contractNo);
    }

    @PostMapping("/orders/{id}/cancel")
    public Map<String,Object> cancel(@PathVariable String id, @RequestParam(required=false) String contractNo) {
        return orderService.cancel(access.internalId(id), contractNo);
    }

    //发送验证码接口
    @PostMapping("/orders/{id}/verification-codes")
    public Map<String,Object> sendVerificationCode(@PathVariable String id, @RequestBody Map<String,Object> body, @RequestParam(required=false) String contractNo) {
        return orderService.sendVerificationCode(access.internalId(id), body, contractNo);
    }

    //订单投保接口
    @PostMapping("/orders/{id}/underwriting")
    public Map<String,Object> underwriting(@PathVariable String id, @RequestBody Map<String,Object> body, @RequestParam(required=false) String contractNo) {
        return orderService.underwriting(access.internalId(id), body, contractNo);
    }

    @GetMapping("/orders/{id}/completion")
    public Map<String,Object> completion(@PathVariable String id, @RequestParam(required=false) String contractNo) {
        return policyService.completion(access.internalId(id), contractNo);
    }

    @PostMapping("/orders/{id}/mock-issuance")
    public Map<String,Object> mockIssuance(@PathVariable String id, @RequestParam(required=false) String contractNo) {
        return policyService.simulateIssuance(access.internalId(id), contractNo);
    }

    @GetMapping("/orders/{id}/documents/{kind}")
    public org.springframework.http.ResponseEntity<byte[]> document(@PathVariable String id, @PathVariable String kind, @RequestParam(required=false) String contractNo) {
        byte[] bytes = policyService.document(access.internalId(id), kind, contractNo).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=mock-" + kind + ".txt")
                .contentType(org.springframework.http.MediaType.parseMediaType("text/plain;charset=UTF-8"))
                .body(bytes);
    }

    @GetMapping("/orders/{id}")
    public Map<String,Object> status(@PathVariable String id, @RequestParam(required=false) String contractNo) {
        return orderService.status(access.internalId(id), contractNo);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<Map<String,String>> handle(ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode()).body(Map.of("message", Objects.toString(e.getReason(), "请求失败")));
    }
}
