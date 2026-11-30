package com.lrj.commerce.app.iam;

import com.lrj.authz.sdk.*;
import com.lrj.commerce.runtime.api.access.EmployeeAccess;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/** 仅接管登记的员工方法与路径，用例层路由仍拦截去掉header后的旧入口。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"commerce.iam.store-read.enabled", "commerce.iam.employee.enabled"}, havingValue = "true")
public class CentralEmployeeConfiguration {
    @Bean CentralEmployeeService centralEmployeeService(CentralAccessClient client, CentralStoreBindingMapper bindings, EmployeeAccess access, com.lrj.commerce.store.management.api.StoreApi stores) {
        return new CentralEmployeeService(client, bindings, access, stores);
    }
    /** 独立authority不等价于ROLE_ADMIN，不能进入未登记的管理接口。 */
    @Bean @Order(-3) SecurityFilterChain centralEmployeeSecurity(HttpSecurity http, CentralEmployeeService service) throws Exception {
        return http.securityMatcher(r -> capability(r) != null && r.getHeader("X-Tenant-Id") != null)
                .csrf(c -> c.disable()).sessionManagement(c -> c.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new EmployeeFilter(service), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(c -> c.anyRequest().hasAuthority("CENTRAL_EMPLOYEE"))
                .exceptionHandling(c -> c.authenticationEntryPoint((req, res, e) -> CentralStoreConfiguration.error(res, 401, "UNAUTHENTICATED"))
                        .accessDeniedHandler((req, res, e) -> CentralStoreConfiguration.error(res, 403, "FORBIDDEN"))).build();
    }
    private static EmployeeAccess.Capability capability(HttpServletRequest r) {
        String path = r.getRequestURI().substring(r.getContextPath().length());
        var extension = extensionCapability(r);
        if (extension != null) return extension;
        if ("GET".equals(r.getMethod()) && ("/v1/admin/inventory".equals(path) || "/v1/operations/inventory/actions".equals(path))) return EmployeeAccess.Capability.INVENTORY_READ;
        if ("POST".equals(r.getMethod()) && "/v1/admin/inventory/receipts".equals(path)) return EmployeeAccess.Capability.INVENTORY_RECEIVE;
        if ("/v1/admin/merchants".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.MERCHANT_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.MERCHANT_CREATE;
        }
        if ("/v1/admin/stores".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.STORE_DIRECTORY_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.STORE_CREATE;
        }
        if (("GET".equals(r.getMethod()) && ("/v1/admin/store-opening-categories".equals(path) || "/v1/admin/store-openings".equals(path)
                    || path.matches("/v1/admin/store-openings/[^/]+(/operation-audits|/readiness)?")))
                || ("POST".equals(r.getMethod()) && ("/v1/admin/store-openings".equals(path)
                    || path.matches("/v1/admin/store-openings/[^/]+/(revise|submit|review|open)")))) {
            return EmployeeAccess.Capability.STORE_CREATE;
        }
        if ("GET".equals(r.getMethod())) {
            if ("/v1/operations/member-cycles/publish-access".equals(path)) return EmployeeAccess.Capability.MEMBER_CYCLE_POLICY_PUBLISH;
            if ("/v1/operations/member-cycles/evaluate-access".equals(path)) return EmployeeAccess.Capability.MEMBER_CYCLE_EVALUATE;
            if ("/v1/operations/member-cycle-benefits/define-access".equals(path)) return EmployeeAccess.Capability.CYCLE_BENEFIT_DEFINE;
            if ("/v1/operations/member-cycle-benefits/grant-access".equals(path)) return EmployeeAccess.Capability.CYCLE_BENEFIT_GRANT;
            if ("/v1/operations/member-behavior/update-access".equals(path)) return EmployeeAccess.Capability.MEMBER_BEHAVIOR_UPDATE;
            if ("/v1/operations/member-behavior/rebuild-access".equals(path)) return EmployeeAccess.Capability.MEMBER_BEHAVIOR_REBUILD;
            if ("/v1/operations/member-tags/define-access".equals(path)) return EmployeeAccess.Capability.MEMBER_TAG_DEFINE;
            if ("/v1/operations/member-tags/assign-access".equals(path)) return EmployeeAccess.Capability.MEMBER_TAG_ASSIGN;
            if ("/v1/operations/member-growth/policy-access".equals(path)) return EmployeeAccess.Capability.GROWTH_POLICY_PUBLISH;
            if ("/v1/operations/member-growth/adjust-access".equals(path)) return EmployeeAccess.Capability.GROWTH_ADJUST;
            if ("/v1/operations/member-growth/recalculate-access".equals(path)) return EmployeeAccess.Capability.GROWTH_RECALCULATE;
            if ("/v1/operations/members/create-access".equals(path)) return EmployeeAccess.Capability.MEMBER_CREATE;
            if ("/v1/operations/members/profile-access".equals(path)) return EmployeeAccess.Capability.MEMBER_PROFILE_UPDATE;
            if ("/v1/operations/members/status-access".equals(path)) return EmployeeAccess.Capability.MEMBER_STATUS_UPDATE;
            if ("/v1/operations/directory/merchants/create-access".equals(path)) return EmployeeAccess.Capability.MERCHANT_CREATE;
            if ("/v1/operations/directory/stores/create-access".equals(path)) return EmployeeAccess.Capability.STORE_CREATE;
        }
        if ("/v1/admin/members".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.MEMBER_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.MEMBER_CREATE;
        }
        if ("GET".equals(r.getMethod()) && path.matches("/v1/admin/members/[A-Za-z0-9_-]{1,100}/history")) return EmployeeAccess.Capability.MEMBER_READ;
        if ("POST".equals(r.getMethod())) {
            if (path.matches("/v1/admin/members/[A-Za-z0-9_-]{1,100}/profile")) return EmployeeAccess.Capability.MEMBER_PROFILE_UPDATE;
            if (path.matches("/v1/admin/members/[A-Za-z0-9_-]{1,100}/status")) return EmployeeAccess.Capability.MEMBER_STATUS_UPDATE;
        }
        if ("GET".equals(r.getMethod()) && path.matches("/v1/admin/member-behavior/[A-Za-z0-9_-]{1,100}(/events)?")) return EmployeeAccess.Capability.MEMBER_BEHAVIOR_READ;
        if ("POST".equals(r.getMethod())) {
            if ("/v1/admin/member-behavior/rebuild".equals(path)) return EmployeeAccess.Capability.MEMBER_BEHAVIOR_REBUILD;
            if (path.matches("/v1/admin/member-behavior/[A-Za-z0-9_-]{1,100}/profile")) return EmployeeAccess.Capability.MEMBER_BEHAVIOR_UPDATE;
        }
        if ("/v1/admin/member-tags".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.MEMBER_TAG_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.MEMBER_TAG_DEFINE;
        }
        if ("GET".equals(r.getMethod()) && path.matches("/v1/admin/member-tags/[A-Za-z0-9_-]{1,100}/assignments")) return EmployeeAccess.Capability.MEMBER_TAG_READ;
        if ("POST".equals(r.getMethod()) && path.matches("/v1/admin/member-tags/[A-Za-z0-9_-]{1,100}/assign")) return EmployeeAccess.Capability.MEMBER_TAG_ASSIGN;
        if ("/v1/admin/member-cycles/policies".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.MEMBER_CYCLE_POLICY_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.MEMBER_CYCLE_POLICY_PUBLISH;
        }
        if ("GET".equals(r.getMethod()) && path.matches("/v1/admin/member-cycles/[A-Za-z0-9_-]{1,100}")) return EmployeeAccess.Capability.MEMBER_CYCLE_READ;
        if ("POST".equals(r.getMethod()) && path.matches("/v1/admin/member-cycles/[A-Za-z0-9_-]{1,100}/evaluate")) return EmployeeAccess.Capability.MEMBER_CYCLE_EVALUATE;
        if ("/v1/admin/member-cycle-benefits".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.CYCLE_BENEFIT_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.CYCLE_BENEFIT_DEFINE;
        }
        if ("POST".equals(r.getMethod()) && path.matches("/v1/admin/member-cycle-benefits/[A-Za-z0-9_-]{1,100}/grant")) return EmployeeAccess.Capability.CYCLE_BENEFIT_GRANT;
        if ("GET".equals(r.getMethod())) {
            if ("/v1/operations/member-points/policy-access".equals(path)) return EmployeeAccess.Capability.POINTS_POLICY_PUBLISH;
            if ("/v1/operations/member-points/adjust-access".equals(path)) return EmployeeAccess.Capability.POINTS_ADJUST;
            if ("/v1/operations/member-points/expire-access".equals(path)) return EmployeeAccess.Capability.POINTS_EXPIRE;
        }
        if ("/v1/admin/member-points/policies".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.POINTS_POLICY_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.POINTS_POLICY_PUBLISH;
        }
        if ("GET".equals(r.getMethod()) && path.matches("/v1/admin/member-points/[A-Za-z0-9_-]{1,100}(/ledger)?")) return EmployeeAccess.Capability.POINTS_READ;
        if ("POST".equals(r.getMethod())) {
            if (path.matches("/v1/admin/member-points/[A-Za-z0-9_-]{1,100}/adjust")) return EmployeeAccess.Capability.POINTS_ADJUST;
            if (path.matches("/v1/admin/member-points/[A-Za-z0-9_-]{1,100}/expire")) return EmployeeAccess.Capability.POINTS_EXPIRE;
        }
        if ("GET".equals(r.getMethod())) {
            if ("/v1/operations/point-offers/define-access".equals(path)) return EmployeeAccess.Capability.POINT_OFFER_DEFINE;
            if ("/v1/operations/point-offers/status-access".equals(path)) return EmployeeAccess.Capability.POINT_OFFER_STATUS_UPDATE;
        }
        if ("GET".equals(r.getMethod()) && "/v1/operations/coupon-definitions/create-access".equals(path)) return EmployeeAccess.Capability.COUPON_DEFINITION_CREATE;
        if ("GET".equals(r.getMethod())) {
            if ("/v1/operations/coupon-deliveries/create-access".equals(path)) return EmployeeAccess.Capability.COUPON_DELIVERY_CREATE;
            if ("/v1/operations/coupon-deliveries/control-access".equals(path)) return EmployeeAccess.Capability.COUPON_DELIVERY_CONTROL;
            if ("/v1/operations/coupon-deliveries/pump-access".equals(path)) return EmployeeAccess.Capability.COUPON_DELIVERY_PUMP;
        }
        if ("/v1/admin/coupon-deliveries".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.COUPON_DELIVERY_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.COUPON_DELIVERY_CREATE;
        }
        if ("POST".equals(r.getMethod()) && "/v1/admin/coupon-deliveries/preview".equals(path)) return EmployeeAccess.Capability.COUPON_DELIVERY_CREATE;
        if ("POST".equals(r.getMethod()) && "/v1/admin/coupon-deliveries/pump".equals(path)) return EmployeeAccess.Capability.COUPON_DELIVERY_PUMP;
        if ("GET".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/coupon-deliveries/[A-Za-z0-9_.:-]{1,64}/recipients")) return EmployeeAccess.Capability.COUPON_DELIVERY_READ;
        if ("POST".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/coupon-deliveries/[A-Za-z0-9_.:-]{1,64}/control")) return EmployeeAccess.Capability.COUPON_DELIVERY_CONTROL;
        if ("/v1/admin/coupon-definitions".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.COUPON_DEFINITION_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.COUPON_DEFINITION_CREATE;
        }
        if ("GET".equals(r.getMethod()) && "/v1/admin/coupon-definitions/revision".equals(path)) return EmployeeAccess.Capability.COUPON_DEFINITION_READ;
        if ("GET".equals(r.getMethod()) && "/v1/operations/rules/create-access".equals(path)) return EmployeeAccess.Capability.RULE_CREATE;
        if ("GET".equals(r.getMethod()) && "/v1/operations/rules/publish-access".equals(path)) return EmployeeAccess.Capability.RULE_PUBLISH;
        if ("GET".equals(r.getMethod()) && "/v1/operations/entitlement-definitions/create-access".equals(path)) return EmployeeAccess.Capability.ENTITLEMENT_DEFINITION_CREATE;
        if ("GET".equals(r.getMethod()) && "/v1/operations/entitlements/resolve-access".equals(path)) return EmployeeAccess.Capability.ENTITLEMENT_RESOLVE;
        if ("/v1/admin/rules".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.RULE_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.RULE_CREATE;
        }
        if ("GET".equals(r.getMethod()) && "/v1/operations/audiences/create-access".equals(path)) return EmployeeAccess.Capability.AUDIENCE_CREATE;
        if ("GET".equals(r.getMethod())) {
            if ("/v1/operations/segments/create-access".equals(path)) return EmployeeAccess.Capability.SEGMENT_CREATE;
            if ("/v1/operations/segments/schedule-access".equals(path)) return EmployeeAccess.Capability.SEGMENT_SCHEDULE;
            if ("/v1/operations/segments/refresh-access".equals(path)) return EmployeeAccess.Capability.SEGMENT_REFRESH;
            if ("/v1/operations/segments/control-access".equals(path)) return EmployeeAccess.Capability.SEGMENT_CONTROL;
            if ("/v1/operations/segments/pump-access".equals(path)) return EmployeeAccess.Capability.SEGMENT_PUMP;
        }
        if ("/v1/admin/audiences".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.AUDIENCE_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.AUDIENCE_CREATE;
        }
        if ("GET".equals(r.getMethod()) && "/v1/admin/audiences/snapshot".equals(path)) return EmployeeAccess.Capability.AUDIENCE_READ;
        if ("GET".equals(r.getMethod())) {
            if ("/v1/operations/campaigns/create-access".equals(path)) return EmployeeAccess.Capability.CAMPAIGN_CREATE;
            if ("/v1/operations/campaigns/preview-access".equals(path)) return EmployeeAccess.Capability.CAMPAIGN_PREVIEW;
            if ("/v1/operations/campaigns/submit-access".equals(path)) return EmployeeAccess.Capability.CAMPAIGN_SUBMIT;
            if ("/v1/operations/campaigns/approve-access".equals(path)) return EmployeeAccess.Capability.CAMPAIGN_APPROVE;
            if ("/v1/operations/campaigns/reject-access".equals(path)) return EmployeeAccess.Capability.CAMPAIGN_REJECT;
            if ("/v1/operations/campaigns/publish-access".equals(path)) return EmployeeAccess.Capability.CAMPAIGN_PUBLISH;
            if ("/v1/operations/campaigns/pause-access".equals(path)) return EmployeeAccess.Capability.CAMPAIGN_PAUSE;
        }
        if ("/v1/admin/campaigns".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.CAMPAIGN_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.CAMPAIGN_CREATE;
        }
        if ("GET".equals(r.getMethod()) && "/v1/admin/campaign-budgets".equals(path)) return EmployeeAccess.Capability.BUDGET_READ;
        // 只登记现有六个版本动作；解码后支持合法冒号，不接受任意能力拼接。
        if ("POST".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/campaigns/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/(preview|submit|approve|reject|publish|pause)")) {
            return switch (r.getServletPath().substring(r.getServletPath().lastIndexOf('/') + 1)) {
                case "preview" -> EmployeeAccess.Capability.CAMPAIGN_PREVIEW;
                case "submit" -> EmployeeAccess.Capability.CAMPAIGN_SUBMIT;
                case "approve" -> EmployeeAccess.Capability.CAMPAIGN_APPROVE;
                case "reject" -> EmployeeAccess.Capability.CAMPAIGN_REJECT;
                case "publish" -> EmployeeAccess.Capability.CAMPAIGN_PUBLISH;
                case "pause" -> EmployeeAccess.Capability.CAMPAIGN_PAUSE;
                default -> null;
            };
        }
        if ("/v1/admin/segments".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.SEGMENT_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.SEGMENT_CREATE;
        }
        if ("POST".equals(r.getMethod()) && "/v1/admin/segments/pump".equals(path)) return EmployeeAccess.Capability.SEGMENT_PUMP;
        // 完整解码路径及有限动作，未知控制动作不会进入中央员工认证链。
        if ("GET".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/segments/[A-Za-z0-9_.:-]{1,64}/runs")) return EmployeeAccess.Capability.SEGMENT_READ;
        if ("POST".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/segments/[A-Za-z0-9_.:-]{1,64}/(schedule|refresh)"))
            return r.getServletPath().endsWith("/schedule") ? EmployeeAccess.Capability.SEGMENT_SCHEDULE : EmployeeAccess.Capability.SEGMENT_REFRESH;
        if ("POST".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/segment-runs/[A-Za-z0-9_.:-]{1,64}/(cancel|retry|retry-announcement)")) return EmployeeAccess.Capability.SEGMENT_CONTROL;
        if ("GET".equals(r.getMethod()) && "/v1/admin/rule-fields".equals(path)) return EmployeeAccess.Capability.RULE_READ;
        // 解码后的合法标识与正版本匹配完整路径，不允许未知规则动作。
        if ("POST".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/rules/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/publish")) return EmployeeAccess.Capability.RULE_PUBLISH;
        if ("/v1/admin/entitlement-definitions".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.ENTITLEMENT_DEFINITION_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.ENTITLEMENT_DEFINITION_CREATE;
        }
        if ("GET".equals(r.getMethod()) && "/v1/admin/entitlements".equals(path)) return EmployeeAccess.Capability.ENTITLEMENT_READ;
        // Servlet路径已按容器规则解码，支持合法冒号标识；仍限定完整路径和业务长度。
        if ("POST".equals(r.getMethod()) && r.getServletPath().matches("/v1/admin/entitlements/[A-Za-z0-9_.:-]{1,64}/resolve")) return EmployeeAccess.Capability.ENTITLEMENT_RESOLVE;
        if ("/v1/admin/point-offers".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.POINT_OFFER_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.POINT_OFFER_DEFINE;
        }
        if ("POST".equals(r.getMethod()) && path.matches("/v1/admin/point-offers/[A-Za-z0-9_-]{1,100}/status")) return EmployeeAccess.Capability.POINT_OFFER_STATUS_UPDATE;
        if ("/v1/admin/member-growth/policies".equals(path)) {
            if ("GET".equals(r.getMethod())) return EmployeeAccess.Capability.GROWTH_POLICY_READ;
            if ("POST".equals(r.getMethod())) return EmployeeAccess.Capability.GROWTH_POLICY_PUBLISH;
        }
        if ("GET".equals(r.getMethod()) && path.matches("/v1/admin/member-growth/[A-Za-z0-9_-]{1,100}(/ledger)?")) return EmployeeAccess.Capability.GROWTH_READ;
        if ("POST".equals(r.getMethod())) {
            if (path.matches("/v1/admin/member-growth/[A-Za-z0-9_-]{1,100}/adjust")) return EmployeeAccess.Capability.GROWTH_ADJUST;
            if (path.matches("/v1/admin/member-growth/[A-Za-z0-9_-]{1,100}/recalculate")) return EmployeeAccess.Capability.GROWTH_RECALCULATE;
        }
        return null;
    }
    /** 新能力按真实封闭路由登记，静态hint不授予目标事实或持久任务来源。 */
    private static EmployeeAccess.Capability extensionCapability(HttpServletRequest r) {
        String path=r.getServletPath(), verb=r.getMethod();
        if ("GET".equals(verb) && path.matches("/v1/admin/fulfillments(/[A-Za-z0-9_.:-]{1,64})?")) return EmployeeAccess.Capability.FULFILLMENT_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/fulfillments/[A-Za-z0-9_.:-]{1,64}/ship")) return EmployeeAccess.Capability.FULFILLMENT_SHIP;
        if ("POST".equals(verb) && path.matches("/v1/admin/fulfillments/[A-Za-z0-9_.:-]{1,64}/deliver")) return EmployeeAccess.Capability.FULFILLMENT_DELIVER;
        if ("GET".equals(verb) && path.matches("/v1/admin/aftersales(/[A-Za-z0-9_.:-]{1,64})?")) return EmployeeAccess.Capability.AFTERSALE_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/aftersales/[A-Za-z0-9_.:-]{1,64}/approve")) return EmployeeAccess.Capability.AFTERSALE_APPROVE;
        if ("POST".equals(verb) && path.matches("/v1/admin/aftersales/[A-Za-z0-9_.:-]{1,64}/reject")) return EmployeeAccess.Capability.AFTERSALE_REJECT;
        if ("POST".equals(verb) && path.matches("/v1/admin/aftersales/[A-Za-z0-9_.:-]{1,64}/receive-return")) return EmployeeAccess.Capability.AFTERSALE_RECEIVE_RETURN;
        if ("GET".equals(verb) && path.matches("/v1/admin/refunds(/[A-Za-z0-9_.:-]{1,64})?")) return EmployeeAccess.Capability.REFUND_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/refunds/[A-Za-z0-9_.:-]{1,64}/reconcile")) return EmployeeAccess.Capability.REFUND_RECONCILE;
        if ("GET".equals(verb) && "/v1/admin/marketing-executions".equals(path)) return EmployeeAccess.Capability.MARKETING_EXECUTION_READ;
        if ("GET".equals(verb) && path.matches("/v1/admin/marketing-executions/[A-Za-z0-9_.:-]{1,64}/[A-Za-z0-9_.:-]{1,64}")) return EmployeeAccess.Capability.MARKETING_EXECUTION_READ;
        if ("GET".equals(verb) && "/v1/admin/marketing-effects".equals(path)) return EmployeeAccess.Capability.MARKETING_EFFECT_READ;
        if ("GET".equals(verb) && "/v1/admin/marketing-effects/journeys".equals(path)) return EmployeeAccess.Capability.MARKETING_EFFECT_READ;
        if ("GET".equals(verb) && "/v1/admin/marketing-effects/deliveries".equals(path)) return EmployeeAccess.Capability.MARKETING_EFFECT_READ;
        if ("POST".equals(verb) && "/v1/admin/marketing-effects/rebuild".equals(path)) return EmployeeAccess.Capability.MARKETING_EFFECT_REBUILD;
        if ("GET".equals(verb) && "/v1/admin/journey-effects".equals(path)) return EmployeeAccess.Capability.MARKETING_EFFECT_READ;
        if ("POST".equals(verb) && "/v1/admin/journeys".equals(path)) return EmployeeAccess.Capability.JOURNEY_CREATE;
        if ("GET".equals(verb) && "/v1/admin/journeys".equals(path)) return EmployeeAccess.Capability.JOURNEY_READ;
        if ("POST".equals(verb) && "/v1/admin/journeys/validate".equals(path)) return EmployeeAccess.Capability.JOURNEY_VALIDATE;
        if ("POST".equals(verb) && path.matches("/v1/admin/journeys/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/preview")) return EmployeeAccess.Capability.JOURNEY_PREVIEW;
        if ("POST".equals(verb) && path.matches("/v1/admin/journeys/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/approve")) return EmployeeAccess.Capability.JOURNEY_APPROVE;
        if ("POST".equals(verb) && path.matches("/v1/admin/journeys/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/pause")) return EmployeeAccess.Capability.JOURNEY_PAUSE;
        if ("POST".equals(verb) && path.matches("/v1/admin/journeys/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/publish")) return EmployeeAccess.Capability.JOURNEY_PUBLISH;
        if ("POST".equals(verb) && path.matches("/v1/admin/journeys/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/reject")) return EmployeeAccess.Capability.JOURNEY_REJECT;
        if ("POST".equals(verb) && path.matches("/v1/admin/journeys/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/submit")) return EmployeeAccess.Capability.JOURNEY_SUBMIT;
        if ("POST".equals(verb) && "/v1/admin/journey-instances".equals(path)) return EmployeeAccess.Capability.JOURNEY_INSTANCE_CREATE;
        if ("GET".equals(verb) && "/v1/admin/journey-instances".equals(path)) return EmployeeAccess.Capability.JOURNEY_INSTANCE_READ;
        if ("GET".equals(verb) && path.matches("/v1/admin/journey-instances/[A-Za-z0-9_.:-]{1,64}/history")) return EmployeeAccess.Capability.JOURNEY_INSTANCE_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/journey-instances/[A-Za-z0-9_.:-]{1,64}/(cancel|retry)")) return EmployeeAccess.Capability.JOURNEY_INSTANCE_CONTROL;
        if ("POST".equals(verb) && "/v1/admin/journeys/pump".equals(path)) return EmployeeAccess.Capability.JOURNEY_PUMP;
        if ("GET".equals(verb) && "/v1/admin/journey-scans".equals(path)) return EmployeeAccess.Capability.JOURNEY_SCAN_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/journey-scans/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/retry")) return EmployeeAccess.Capability.JOURNEY_SCAN_RETRY;
        if ("GET".equals(verb) && "/v1/admin/orders".equals(path)) return EmployeeAccess.Capability.ORDER_READ;
        if ("GET".equals(verb) && path.matches("/v1/admin/orders/[A-Za-z0-9_.:-]{1,64}")) return EmployeeAccess.Capability.ORDER_READ;
        if ("GET".equals(verb) && path.matches("/v1/admin/orders/[A-Za-z0-9_.:-]{1,64}/payment")) return EmployeeAccess.Capability.PAYMENT_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/orders/[A-Za-z0-9_.:-]{1,64}/payment/reconcile")) return EmployeeAccess.Capability.PAYMENT_RECONCILE;
        if ("POST".equals(verb) && "/v1/admin/ops-pages".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_CREATE;
        if ("GET".equals(verb) && "/v1/admin/ops-pages".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_READ;
        if ("POST".equals(verb) && "/v1/admin/ops-pages/preview".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_PREVIEW;
        if ("GET".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/render")) return EmployeeAccess.Capability.OPS_PAGE_READ;
        if ("GET".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/versions")) return EmployeeAccess.Capability.OPS_PAGE_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/approve")) return EmployeeAccess.Capability.OPS_PAGE_APPROVE;
        if ("POST".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/pause")) return EmployeeAccess.Capability.OPS_PAGE_PAUSE;
        if ("POST".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/publish")) return EmployeeAccess.Capability.OPS_PAGE_PUBLISH;
        if ("POST".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/reject")) return EmployeeAccess.Capability.OPS_PAGE_REJECT;
        if ("POST".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/rollback")) return EmployeeAccess.Capability.OPS_PAGE_ROLLBACK;
        if ("POST".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/submit")) return EmployeeAccess.Capability.OPS_PAGE_SUBMIT;
        if ("POST".equals(verb) && path.matches("/v1/admin/ops-pages/[A-Za-z0-9_.:-]{1,64}/[1-9][0-9]{0,18}/actions/[A-Za-z0-9_.:-]{1,64}")) return EmployeeAccess.Capability.OPS_PAGE_EXECUTE;
        if ("POST".equals(verb) && "/v1/admin/orders/expire".equals(path)) return EmployeeAccess.Capability.ORDER_EXPIRE;
        if ("POST".equals(verb) && path.matches("/v1/admin/orders/[A-Za-z0-9_.:-]{1,64}/expiry/retry")) return EmployeeAccess.Capability.ORDER_EXPIRY_RETRY;
        if ("POST".equals(verb) && "/v1/admin/events/pump".equals(path)) return EmployeeAccess.Capability.EVENT_PUMP;
        if ("GET".equals(verb) && "/v1/admin/events".equals(path)) return EmployeeAccess.Capability.EVENT_READ;
        if ("GET".equals(verb) && "/v1/admin/events/health".equals(path)) return EmployeeAccess.Capability.EVENT_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/events/[A-Za-z0-9_.:-]{1,64}/retry")) return EmployeeAccess.Capability.EVENT_RETRY;
        if ("GET".equals(verb) && "/v1/admin/runtime/work-types".equals(path)) return EmployeeAccess.Capability.RUNTIME_READ;
        if ("GET".equals(verb) && "/v1/admin/runtime/stopped".equals(path)) return EmployeeAccess.Capability.RUNTIME_READ;
        if ("POST".equals(verb) && "/v1/admin/runtime/recoveries".equals(path)) return EmployeeAccess.Capability.RUNTIME_RECOVER;
        if ("GET".equals(verb) && "/v1/admin/runtime/recoveries".equals(path)) return EmployeeAccess.Capability.RUNTIME_READ;
        if ("GET".equals(verb) && "/v1/admin/runtime/replay/classifications".equals(path)) return EmployeeAccess.Capability.RUNTIME_READ;
        if ("POST".equals(verb) && "/v1/admin/runtime/replay/dry-run".equals(path)) return EmployeeAccess.Capability.RUNTIME_REPLAY_PREVIEW;
        if ("POST".equals(verb) && "/v1/admin/runtime/replays".equals(path)) return EmployeeAccess.Capability.RUNTIME_REPLAY_CREATE;
        if ("GET".equals(verb) && "/v1/admin/runtime/replays".equals(path)) return EmployeeAccess.Capability.RUNTIME_READ;
        if ("GET".equals(verb) && path.matches("/v1/admin/runtime/replays/[A-Za-z0-9_.:-]{1,64}")) return EmployeeAccess.Capability.RUNTIME_READ;
        if ("POST".equals(verb) && path.matches("/v1/admin/runtime/replays/[A-Za-z0-9_.:-]{1,64}/control")) return EmployeeAccess.Capability.RUNTIME_REPLAY_CONTROL;
        if ("GET".equals(verb) && "/v1/admin/dashboard".equals(path)) return EmployeeAccess.Capability.DASHBOARD_READ;
        if ("GET".equals(verb) && "/v1/operations/dashboard/read-access".equals(path)) return EmployeeAccess.Capability.DASHBOARD_READ;
        if ("GET".equals(verb) && "/v1/operations/orders/read-access".equals(path)) return EmployeeAccess.Capability.ORDER_READ;
        if ("GET".equals(verb) && "/v1/operations/orders/expire-access".equals(path)) return EmployeeAccess.Capability.ORDER_EXPIRE;
        if ("GET".equals(verb) && "/v1/operations/orders/expiry-retry-access".equals(path)) return EmployeeAccess.Capability.ORDER_EXPIRY_RETRY;
        if ("GET".equals(verb) && "/v1/operations/payments/read-access".equals(path)) return EmployeeAccess.Capability.PAYMENT_READ;
        if ("GET".equals(verb) && "/v1/operations/payments/reconcile-access".equals(path)) return EmployeeAccess.Capability.PAYMENT_RECONCILE;
        if ("GET".equals(verb) && "/v1/operations/fulfillments/read-access".equals(path)) return EmployeeAccess.Capability.FULFILLMENT_READ;
        if ("GET".equals(verb) && "/v1/operations/fulfillments/ship-access".equals(path)) return EmployeeAccess.Capability.FULFILLMENT_SHIP;
        if ("GET".equals(verb) && "/v1/operations/fulfillments/deliver-access".equals(path)) return EmployeeAccess.Capability.FULFILLMENT_DELIVER;
        if ("GET".equals(verb) && "/v1/operations/aftersales/read-access".equals(path)) return EmployeeAccess.Capability.AFTERSALE_READ;
        if ("GET".equals(verb) && "/v1/operations/aftersales/approve-access".equals(path)) return EmployeeAccess.Capability.AFTERSALE_APPROVE;
        if ("GET".equals(verb) && "/v1/operations/aftersales/reject-access".equals(path)) return EmployeeAccess.Capability.AFTERSALE_REJECT;
        if ("GET".equals(verb) && "/v1/operations/aftersales/receive-return-access".equals(path)) return EmployeeAccess.Capability.AFTERSALE_RECEIVE_RETURN;
        if ("GET".equals(verb) && "/v1/operations/refunds/read-access".equals(path)) return EmployeeAccess.Capability.REFUND_READ;
        if ("GET".equals(verb) && "/v1/operations/refunds/reconcile-access".equals(path)) return EmployeeAccess.Capability.REFUND_RECONCILE;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/read-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_READ;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/create-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_CREATE;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/preview-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_PREVIEW;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/submit-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_SUBMIT;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/approve-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_APPROVE;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/reject-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_REJECT;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/publish-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_PUBLISH;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/pause-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_PAUSE;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/rollback-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_ROLLBACK;
        if ("GET".equals(verb) && "/v1/operations/ops-pages/execute-access".equals(path)) return EmployeeAccess.Capability.OPS_PAGE_EXECUTE;
        if ("GET".equals(verb) && "/v1/operations/events/read-access".equals(path)) return EmployeeAccess.Capability.EVENT_READ;
        if ("GET".equals(verb) && "/v1/operations/events/pump-access".equals(path)) return EmployeeAccess.Capability.EVENT_PUMP;
        if ("GET".equals(verb) && "/v1/operations/events/retry-access".equals(path)) return EmployeeAccess.Capability.EVENT_RETRY;
        if ("GET".equals(verb) && "/v1/operations/runtime/read-access".equals(path)) return EmployeeAccess.Capability.RUNTIME_READ;
        if ("GET".equals(verb) && "/v1/operations/runtime/recover-access".equals(path)) return EmployeeAccess.Capability.RUNTIME_RECOVER;
        if ("GET".equals(verb) && "/v1/operations/runtime/replay-preview-access".equals(path)) return EmployeeAccess.Capability.RUNTIME_REPLAY_PREVIEW;
        if ("GET".equals(verb) && "/v1/operations/runtime/replay-create-access".equals(path)) return EmployeeAccess.Capability.RUNTIME_REPLAY_CREATE;
        if ("GET".equals(verb) && "/v1/operations/runtime/replay-control-access".equals(path)) return EmployeeAccess.Capability.RUNTIME_REPLAY_CONTROL;
        if ("GET".equals(verb) && "/v1/operations/journeys/create-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_CREATE;
        if ("GET".equals(verb) && "/v1/operations/journeys/validate-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_VALIDATE;
        if ("GET".equals(verb) && "/v1/operations/journeys/preview-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_PREVIEW;
        if ("GET".equals(verb) && "/v1/operations/journeys/submit-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_SUBMIT;
        if ("GET".equals(verb) && "/v1/operations/journeys/approve-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_APPROVE;
        if ("GET".equals(verb) && "/v1/operations/journeys/reject-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_REJECT;
        if ("GET".equals(verb) && "/v1/operations/journeys/publish-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_PUBLISH;
        if ("GET".equals(verb) && "/v1/operations/journeys/pause-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_PAUSE;
        if ("GET".equals(verb) && "/v1/operations/journeys/pump-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_PUMP;
        if ("GET".equals(verb) && "/v1/operations/journey-instances/create-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_INSTANCE_CREATE;
        if ("GET".equals(verb) && "/v1/operations/journey-instances/control-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_INSTANCE_CONTROL;
        if ("GET".equals(verb) && "/v1/operations/journey-scans/retry-access".equals(path)) return EmployeeAccess.Capability.JOURNEY_SCAN_RETRY;
        if ("GET".equals(verb) && "/v1/operations/marketing-effects/rebuild-access".equals(path)) return EmployeeAccess.Capability.MARKETING_EFFECT_REBUILD;
        return null;
    }
    /** 只有准确业务POST允许保存长期来源；后续GET资格提示仍使用短引用。 */
    private static boolean durablePost(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && ("/v1/admin/journey-instances".equals(request.getServletPath()) || "/v1/admin/runtime/replays".equals(request.getServletPath()) || "/v1/admin/coupon-deliveries".equals(request.getServletPath())
                || request.getServletPath().matches("/v1/admin/coupon-deliveries/[A-Za-z0-9_.:-]{1,64}/control"));
    }
    private static final class EmployeeFilter extends OncePerRequestFilter {
        private final CentralEmployeeService service;
        EmployeeFilter(CentralEmployeeService service) { this.service = service; }
        @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
            SecurityContextHolder.clearContext(); response.setHeader("Cache-Control", "no-store");
            try {
                String header = single(request, "Authorization"), tenant = single(request, "X-Tenant-Id");
                if (!header.startsWith("Bearer ")) throw new CentralAccessException(401);
                var actor = service.authenticate(header.substring(7), tenant, capability(request), durablePost(request));
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of(new SimpleGrantedAuthority("CENTRAL_EMPLOYEE"))));
                SecurityContextHolder.setContext(context);
            } catch (CentralAccessException e) { CentralStoreConfiguration.error(response, e.status(), e.status() == org.springframework.http.HttpStatus.UNAUTHORIZED.value() ? "UNAUTHENTICATED" : "UNAVAILABLE"); return; }
            catch (AccessDeniedException e) { CentralStoreConfiguration.error(response, 403, "FORBIDDEN"); return; }
            catch (IllegalArgumentException e) { CentralStoreConfiguration.error(response, 400, "INVALID_ARGUMENT"); return; }
            catch (org.springframework.dao.DataAccessException e) { CentralStoreConfiguration.error(response, 503, "UNAVAILABLE"); return; }
            try { chain.doFilter(request, response); } finally { SecurityContextHolder.clearContext(); }
        }
        private static String single(HttpServletRequest request, String name) {
            var headers = request.getHeaders(name);
            if (headers == null || !headers.hasMoreElements()) throw new CentralAccessException(401);
            String value = headers.nextElement();
            if (headers.hasMoreElements() || value == null || value.isBlank()) throw new CentralAccessException(401);
            return value;
        }
    }
}
