package com.example.platform.config.datasource;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

/**
 * TransactionRoutingAspect — AOP aspect tự động set routing key dựa trên @Transactional.
 *
 * <p>Cách hoạt động:
 * <ul>
 *   <li>Intercept tất cả method có @Transactional</li>
 *   <li>Kiểm tra readOnly = true → set FOLLOWER</li>
 *   <li>readOnly = false (default) → set LEADER</li>
 *   <li>Sau khi method xong → clear ThreadLocal</li>
 * </ul>
 *
 * <p>@Order(Ordered.HIGHEST_PRECEDENCE): chạy TRƯỚC TransactionInterceptor.
 * Nếu chạy SAU → connection đã lấy rồi, routing key không có tác dụng.
 *
 * <p>Tại sao dùng @Around thay vì @Before + @After:
 * <ul>
 *   <li>@Around cho phép try-finally → đảm bảo clear() luôn chạy kể cả khi exception</li>
 *   <li>Atomic: set → execute → clear trong 1 block</li>
 * </ul>
 *
 * <p>Design pattern: Cross-cutting Concern (AOP).
 * Routing logic tách hoàn toàn khỏi business logic — service layer không biết routing.
 * SOLID — Open/Closed Principle: thêm routing mà không sửa service code.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TransactionRoutingAspect {

    private static final Logger log = LoggerFactory.getLogger(TransactionRoutingAspect.class);

    /**
     * Intercept tất cả method có @Transactional trong package com.example.platform.
     *
     * <p>Pointcut: @annotation(Transactional) — match method-level annotation.
     * Cũng match @Transactional trên class nếu không override ở method.
     */
    @Around("@annotation(org.springframework.transaction.annotation.Transactional)")
    public Object routeDataSource(ProceedingJoinPoint joinPoint) throws Throwable {
        // Lấy @Transactional annotation từ method
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        Transactional transactional = method.getAnnotation(Transactional.class);

        // Nếu method không có @Transactional trực tiếp, kiểm tra class-level
        if (transactional == null) {
            transactional = joinPoint.getTarget().getClass().getAnnotation(Transactional.class);
        }

        // Determine routing: readOnly → FOLLOWER, else → LEADER
        DataSourceType targetType;
        if (transactional != null && transactional.readOnly()) {
            targetType = DataSourceType.FOLLOWER;
        } else {
            targetType = DataSourceType.LEADER;
        }

        log.debug("Routing to {} for method: {}.{}",
                targetType,
                joinPoint.getTarget().getClass().getSimpleName(),
                method.getName());

        try {
            // Set routing key TRƯỚC khi transaction bắt đầu
            DataSourceContextHolder.set(targetType);
            // Proceed: TransactionInterceptor sẽ chạy SAU aspect này
            // → lấy connection từ RoutingDataSource → đi đúng DB
            return joinPoint.proceed();
        } finally {
            // LUÔN clear — tránh ThreadLocal leak khi Tomcat reuse thread
            DataSourceContextHolder.clear();
        }
    }
}
