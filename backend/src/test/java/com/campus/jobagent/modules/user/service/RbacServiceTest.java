package com.campus.jobagent.modules.user.service;

import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.user.mapper.SysPermissionMapper;
import com.campus.jobagent.modules.user.mapper.SysRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RbacServiceTest {

    @Mock
    private SysPermissionMapper sysPermissionMapper;

    @Mock
    private SysRoleMapper sysRoleMapper;

    private RbacService rbacService;

    @BeforeEach
    void setUp() {
        rbacService = new RbacService(sysPermissionMapper, sysRoleMapper);
    }

    @Test
    void deleteRoleRejectsSystemRole() {
        when(sysPermissionMapper.selectRoleIdByCode("STUDENT")).thenReturn(1L);

        BizException exception = assertThrows(BizException.class,
                () -> rbacService.deleteRole("STUDENT"));

        assertEquals(ResultCode.BUSINESS_ERROR.getCode(), exception.getCode());
        assertEquals("系统内置角色不能删除", exception.getMessage());
    }

    @Test
    void deleteRoleRejectsRoleWithUsers() {
        when(sysPermissionMapper.selectRoleIdByCode("INTERN")).thenReturn(10L);
        when(sysRoleMapper.countRoleUsers("INTERN", 10L)).thenReturn(2L);

        BizException exception = assertThrows(BizException.class,
                () -> rbacService.deleteRole("INTERN"));

        assertEquals(ResultCode.BUSINESS_ERROR.getCode(), exception.getCode());
        assertEquals("该角色仍有用户，不能删除", exception.getMessage());
    }

    @Test
    void deleteRoleCleansAssociationsAndReturnsMatrix() {
        when(sysPermissionMapper.selectRoleIdByCode("INTERN")).thenReturn(10L);
        when(sysRoleMapper.countRoleUsers("INTERN", 10L)).thenReturn(0L);
        when(sysRoleMapper.deleteRole(10L)).thenReturn(1);
        when(sysPermissionMapper.findRolePermRows()).thenReturn(List.of());

        List<?> matrix = rbacService.deleteRole(" INTERN ");

        assertEquals(List.of(), matrix);
        verify(sysRoleMapper).deleteRoleUserLinks(10L);
        verify(sysPermissionMapper).deleteRolePermissions(10L);
        verify(sysRoleMapper).deleteRole(10L);
    }
}
