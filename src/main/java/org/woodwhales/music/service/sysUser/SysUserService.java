package org.woodwhales.music.service.sysUser;

import cn.hutool.core.date.DateUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.woodwhales.music.config.SystemConfig;
import org.woodwhales.music.entity.SysConfig;
import org.woodwhales.music.entity.SysUser;
import org.woodwhales.music.mapper.SysUserMapper;
import org.woodwhales.music.service.sysConfig.SysConfigService;

import java.util.Objects;

/**
 * @author woodwhales on 2024-05-12 20:32
 */
@Slf4j
@Service
@Transactional(rollbackFor = Exception.class)
public class SysUserService extends ServiceImpl<SysUserMapper, SysUser> {

    /**
     * 后台管理员账号名
     */
    private static final String ADMIN_USERNAME = "admin";

    /**
     * SYSTEM_RESET_PASSWORD 一次性消费标记在 sys_config 表中的 config_key
     */
    private static final String ADMIN_PASSWORD_RESET_CONSUMED_KEY = "admin_password_reset_consumed";

    /**
     * system.init.password 未配置时的兜底默认值（与 .env/compose 默认一致）；
     * 密码强弱由部署配置决定，代码不做弱值拦截
     */
    private static final String DEFAULT_INIT_PASSWORD = "admin";

    /**
     * V2 历史版本预置 admin 的密码哈希（V2__init_data.sql 第 9479 行）。
     * 该哈希已随开源源码公开，可被离线暴力破解，命中即视为需要治理的安全风险。
     */
    private static final String LEAKED_SEED_PASSWORD_HASH = "$2a$10$/9jihkf72qwMw7eSbhEEHOQhPmUZZcZA68uLRFCSUltMCWbWhvS5W";

    @Autowired
    private SystemConfig systemConfig;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private Environment environment;

    @Autowired
    private SysConfigService sysConfigService;

    @PostConstruct
    public void init() {
        // 显式运维动作：SYSTEM_RESET_PASSWORD 优先级最高，处理完直接返回，不再走初始化分支
        String resetPassword = environment.getProperty("SYSTEM_RESET_PASSWORD");
        if(StringUtils.isNotBlank(resetPassword)) {
            this.resetAdminPassword(resetPassword);
            return;
        }

        SysUser sysUser = this.getOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, ADMIN_USERNAME));

        // 种子哈希守卫：admin 已存在且密码命中 V2 历史版本预置的公开哈希（已随开源代码公开）时，
        // 在「admin 存在→跳过初始化」之前先行治理：命中即视为密码不可信，按 SYSTEM_INIT_PASSWORD
        // 配置重走初始化（未配置时兜底默认值）。守卫重置不写 admin_password_reset_consumed
        // 消费标记（重置后哈希不再命中，守卫天然幂等）。
        if(Objects.nonNull(sysUser) && LEAKED_SEED_PASSWORD_HASH.equals(sysUser.getPassword())) {
            this.guardLeakedSeedPassword(sysUser);
        }

        // 仅在首次启动（数据库无 admin 账号）时用 system.init.password 初始化密码；
        // 已有账号后不在启动流程重置，避免「改掉密码后又被自动改回默认值」的问题。
        // 忘记密码时，可改用 SYSTEM_RESET_PASSWORD 环境变量做一次性快捷重置（见 resetAdminPassword）。
        if(Objects.nonNull(sysUser)) {
            log.info("admin 账号已存在，跳过密码初始化");
            return;
        }

        String password = systemConfig.getPassword();
        if(StringUtils.isBlank(password)) {
            password = DEFAULT_INIT_PASSWORD;
            log.warn("未配置 system.init.password，使用默认弱密码 'admin'，请尽快登录后台并更换密码");
        }
        String encodePassword = passwordEncoder.encode(password);
        sysUser = new SysUser();
        sysUser.setUsername(ADMIN_USERNAME);
        sysUser.setPassword(encodePassword);
        sysUser.setTwoFactorSecret("");
        sysUser.setTwoFactorEnabled(false);
        this.saveOrUpdate(sysUser);
        log.info("admin 账号初始化完成");
    }

    /**
     * 种子哈希守卫：admin 使用 V2 历史版本预置的公开密码哈希时的启动治理（重新初始化）。
     * 命中公开哈希即视为密码不可信，重走一遍初始化：
     * 1. system.init.password 非空：无论取值为何（含默认值 admin，由部署者决定），自动重置 admin 密码为该值并清除 2FA；
     * 2. system.init.password 为空：与 init() 初始化分支同款兜底（默认值 admin + 同款告警提示）。
     * 不写 admin_password_reset_consumed 消费标记（重置后哈希不再命中，守卫天然幂等）。
     * 处理完后由调用方继续走「admin 存在→跳过初始化」分支，不会重复初始化。
     *
     * @param admin 已命中公开哈希的 admin 账号记录
     */
    private void guardLeakedSeedPassword(SysUser admin) {
        String initPassword = systemConfig.getPassword();
        boolean useDefault = StringUtils.isBlank(initPassword);
        if(useDefault) {
            log.warn("未配置 system.init.password，使用默认弱密码 'admin'，请尽快登录后台并更换密码");
        }
        String targetPassword = useDefault ? DEFAULT_INIT_PASSWORD : initPassword;
        admin.setPassword(passwordEncoder.encode(targetPassword));
        admin.setTwoFactorSecret("");
        admin.setTwoFactorEnabled(false);
        this.saveOrUpdate(admin);
        log.error("检测到 admin 使用 V2 历史版本预置的公开密码哈希，已按 SYSTEM_INIT_PASSWORD 配置自动重置（{}），请尽快登录并修改密码", useDefault ? "未配置，使用默认值" : "来自部署配置");
    }

    /**
     * 通过 SYSTEM_RESET_PASSWORD 环境变量快捷重置 admin 密码（一次性消费）：
     * 1. 首次执行：重置 admin 密码并清除 2FA，同时在 sys_config 表写入 admin_password_reset_consumed 消费标记；
     * 2. 标记已存在：跳过重置，不做任何写操作，避免该变量长期遗留导致密码被反复重置。
     *
     * @param resetPassword 重置后的明文密码（显式运维动作，不做弱密码拦截）
     */
    private void resetAdminPassword(String resetPassword) {
        SysConfig consumed = sysConfigService.lambdaQuery()
                .eq(SysConfig::getConfigKey, ADMIN_PASSWORD_RESET_CONSUMED_KEY)
                .one();
        if(Objects.nonNull(consumed)) {
            log.warn("SYSTEM_RESET_PASSWORD 已消费过一次，本次跳过重置。如需再次重置：删除 sys_config 中 key=admin_password_reset_consumed 的记录后重启");
            return;
        }

        SysUser admin = this.getOne(Wrappers.<SysUser>lambdaQuery()
                .eq(SysUser::getUsername, ADMIN_USERNAME));
        if(Objects.isNull(admin)) {
            // admin 不存在时与初始化合并处理：直接按 RESET 值创建
            admin = new SysUser();
            admin.setUsername(ADMIN_USERNAME);
            log.warn("admin 账号不存在，将按 SYSTEM_RESET_PASSWORD 创建 admin 账号");
        }
        admin.setPassword(passwordEncoder.encode(resetPassword));
        admin.setTwoFactorSecret("");
        admin.setTwoFactorEnabled(false);
        this.saveOrUpdate(admin);

        // 写入一次性消费标记，value 记录重置时间，防止该变量长期遗留导致密码被反复重置
        SysConfig sysConfig = new SysConfig();
        sysConfig.setConfigKey(ADMIN_PASSWORD_RESET_CONSUMED_KEY);
        sysConfig.setConfigContent(DateUtil.now());
        sysConfigService.saveOrUpdate(sysConfig);

        log.warn("已通过 SYSTEM_RESET_PASSWORD 重置 admin 密码并清除 2FA（显式运维动作，未做弱密码拦截，请设置强密码），请尽快登录修改密码并从部署配置中移除该环境变量");
    }

}
