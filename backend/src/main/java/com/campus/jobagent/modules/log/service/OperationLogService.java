package com.campus.jobagent.modules.log.service;

import com.campus.jobagent.modules.log.entity.SysOperationLog;
import com.campus.jobagent.modules.log.mapper.SysOperationLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * 操作日志服务：异步写库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OperationLogService {

    private final SysOperationLogMapper operationLogMapper;

    @Async("logTaskExecutor")
    public void recordAsync(SysOperationLog entry) {
        try {
            operationLogMapper.insert(entry);
        } catch (Exception e) {
            log.error("写入操作日志失败 uri={}", entry.getRequestUri(), e);
        }
    }
}
