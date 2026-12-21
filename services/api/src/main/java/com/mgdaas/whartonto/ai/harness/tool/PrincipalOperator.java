package com.mgdaas.whartonto.ai.harness.tool;

import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;

import java.util.function.Supplier;

@FunctionalInterface
public interface PrincipalOperator {

    <T> T operate(CurrentUser principal, Supplier<T> action);

    static PrincipalOperator threadLocal() {
        // 抽象方法自带 <T> 类型参数，JLS 15.27.3 禁止以 lambda 实现，须用匿名类
        return new PrincipalOperator() {
            @Override
            public <T> T operate(CurrentUser principal, Supplier<T> action) {
                CurrentUserContext.set(principal);
                try {
                    return action.get();
                } finally {
                    CurrentUserContext.clear();
                }
            }
        };
    }
}
