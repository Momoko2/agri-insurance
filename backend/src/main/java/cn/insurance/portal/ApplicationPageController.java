package cn.insurance.portal;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class ApplicationPageController {
    @GetMapping({"/m/product/detail", "/m/order/apply", "/m/order/payment-success", "/m/policy/detail", "/apply", "/payment-success", "/policy"})
    public String applicationPage() {
        return "forward:/index.html";
    }
}
