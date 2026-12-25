package cn.insurance.portal;

import java.util.List;
import java.util.Map;

/** Product-specific reading materials. Replace demo text with approved product documents. */
public final class ProductDocuments {
    private ProductDocuments() { }

    public static Map<String,Object> welcomeForProduct(String productId) {
        if (!isDemoProduct(productId)) return Map.of();
        return Map.of("title", "温馨提示", "content", "<p><strong>您即将进入投保流程，为确保投保顺利，请了解以下信息：</strong></p><ul><li>请仔细阅读产品资料及保险条款，确认保障内容符合您的需求。</li><li>请如实填写投保人、被保人和设备信息，并确认融资合同信息。</li><li>本页面当前为功能演示，请勿填写真实客户资料。</li></ul>",
            "sections", List.of(
                Map.of("title", "产品资料及保险条款（模拟）", "content", "<p>请在投保前阅读产品资料、保险责任及责任免除，确认保障范围、保险金额和保险期限符合您的需求。</p><p>以下内容仅用于页面效果演示，具体保障内容以正式保险条款和保单为准。</p>"),
                Map.of("title", "投保信息填写说明（模拟）", "content", "<p>请如实填写并核对投保人、被保险人、保险标的和融资合同信息。保障期限应符合页面提示并覆盖融资租赁期限。</p><p>提交前请确认所选保障责任、保费及联系信息。</p>"),
                Map.of("title", "演示及个人信息说明", "content", "<p>本页面目前仅供功能演示，请勿输入真实客户资料。示例文案不能替代正式投保须知或隐私声明。</p><p>正式办理前，请以经确认的产品资料和个人信息处理规则为准。</p>")));
    }

    public static List<Map<String,String>> forProduct(String productId) {
        if (!isDemoProduct(productId)) return List.of();
        return List.of(
            Map.of("title", "投保须知（模拟）", "content", "<p>以下为模拟材料，正式投保前请替换为经确认的产品资料。</p><p><strong>请如实填写投保信息</strong>，并确认保险期限和保障范围。</p>"),
            Map.of("title", "保险条款（模拟）", "content", "<p>以下内容仅供功能测试。</p><p><span style=\"color:#d93025\">请仔细阅读保险责任和责任免除。</span></p>"));
    }

    private static boolean isDemoProduct(String productId) {
        return "1".equals(productId) || "3".equals(productId);
    }
}
