package com.zhanshuihua.meeting.common.aop;

import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 业务 Service 耗时与异常监控切面（纯日志，不改任何业务数据）：
 * 1. 环绕通知统计每个 public 业务方法的执行耗时；
 * 2. 耗时 >= 200ms 记 WARN「慢调用」，便于答辩现场定位性能瓶颈；
 * 3. 方法抛出异常时记录异常类型与消息后原样抛出，
 *    仍由 GlobalExceptionHandler 统一转成 Result 响应，切面不吞异常。
 *
 * Order(0) 让切面位于事务拦截器外层，统计到的耗时包含事务提交；
 * 同类内部自调用不经过代理，不会被统计（Spring AOP 的固有边界）。
 */
@Slf4j
@Aspect
@Component
@Order(0)
public class ServiceTimingAspect {

    private static final long SLOW_THRESHOLD_MS = 200;

    /** 切入点：所有业务 service 包下类的 public 方法 */
    @Pointcut("execution(public * com.zhanshuihua.meeting..service..*(..))")
    public void businessServiceMethods() {
    }

    @Around("businessServiceMethods()")
    public Object measure(ProceedingJoinPoint joinPoint) throws Throwable {
        long startNanos = System.nanoTime();
        String method = joinPoint.getSignature().toShortString();
        try {
            Object result = joinPoint.proceed();
            long costMs = (System.nanoTime() - startNanos) / 1_000_000;
            if (costMs >= SLOW_THRESHOLD_MS) {
                log.warn("[慢调用] {} 耗时 {}ms", method, costMs);
            } else {
                log.debug("[耗时] {} {}ms", method, costMs);
            }
            return result;
        } catch (Throwable ex) {
            long costMs = (System.nanoTime() - startNanos) / 1_000_000;
            log.warn("[业务异常] {} 执行 {}ms 后抛出 {}: {}",
                    method, costMs, ex.getClass().getSimpleName(), ex.getMessage());
            throw ex;
        }
    }
}