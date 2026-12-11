package com.yx.web.task;

import com.yx.common.core.domain.entity.SysUser;
import com.yx.common.core.domain.model.LoginUser;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.system.mapper.SysUserMapper;
import java.util.Set;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Quartz 没有登录会话；以本系统启用的管理员身份执行明确的同步任务并保留审计身份。 */
@Component
public class NoonScheduledIdentity {
 private final SysUserMapper users; private final SiteAuthGuard guard;
 public NoonScheduledIdentity(SysUserMapper users,SiteAuthGuard guard){this.users=users;this.guard=guard;}
 public void run(Runnable action) {
  var previous=SecurityContextHolder.getContext();
  SysUser user=users.selectUserById(1L);
  if(user==null) throw new IllegalStateException("定时任务管理员账号不存在");
  var principal=new LoginUser(user.getUserId(),user.getDeptId(),user,Set.of("noon:sales:order:deliver","noon:sales:order:import","noon:inventory:asn:receive"));
  var context=SecurityContextHolder.createEmptyContext();
  context.setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,principal.getAuthorities()));
  SecurityContextHolder.setContext(context);
  try { guard.requireAdministrator(); action.run(); } finally { SecurityContextHolder.setContext(previous); }
 }
}
