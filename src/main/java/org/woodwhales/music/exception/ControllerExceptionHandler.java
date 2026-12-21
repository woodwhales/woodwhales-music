package org.woodwhales.music.exception;

import cn.woodwhales.common.model.enums.RespCodeEnum;
import cn.woodwhales.common.model.result.BaseRespResult;
import cn.woodwhales.common.model.vo.RespVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.woodwhales.music.config.TraceIdFilter;
import org.woodwhales.music.enums.AppRespCodeEnum;

import java.util.Objects;

/**
 * 全局异常处理器：按异常类型分层返回不同 HTTP 状态码，并透传 traceId
 *
 * @author woodwhales
 */
@Slf4j
@RestControllerAdvice
public class ControllerExceptionHandler {

	private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

	/**
	 * 参数校验失败 -> 400
	 */
	@ExceptionHandler(value = MethodArgumentNotValidException.class)
	public ResponseEntity<RespVO<Void>> handleInvalid(MethodArgumentNotValidException exception,
													  HttpServletResponse response) {
		String msg = exception.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
		log.warn("traceId={}, 参数校验失败: {}", MDC.get(TraceIdFilter.TRACE_ID_KEY), msg);
		return build(response, HttpStatus.BAD_REQUEST, RespCodeEnum.ERROR, msg);
	}

	/**
	 * 已登录但无权限 -> 403
	 */
	@ExceptionHandler(value = AccessDeniedException.class)
	public ResponseEntity<RespVO<Void>> handleAccessDenied(AccessDeniedException exception,
														   HttpServletResponse response) {
		String msg = "无权限访问";
		log.warn("traceId={}, 无权限访问: {}", MDC.get(TraceIdFilter.TRACE_ID_KEY), exception.getMessage());
		return build(response, HttpStatus.FORBIDDEN, RespCodeEnum.ERROR, msg);
	}

	/**
	 * 未登录或登录已过期 -> 401
	 */
	@ExceptionHandler(value = AuthenticationException.class)
	public ResponseEntity<RespVO<Void>> handleAuthentication(AuthenticationException exception,
															 HttpServletResponse response) {
		String msg = "未登录或登录已过期";
		log.warn("traceId={}, 认证失败: {}", MDC.get(TraceIdFilter.TRACE_ID_KEY), exception.getMessage());
		return build(response, HttpStatus.UNAUTHORIZED, RespCodeEnum.ERROR, msg);
	}

	/**
	 * 业务数据不存在 -> 404，msg 透传异常 message
	 */
	@ExceptionHandler(value = DataNotFoundException.class)
	public ResponseEntity<RespVO<Void>> handleDataNotFound(DataNotFoundException exception,
														   HttpServletResponse response) {
		String msg = exception.getMessage();
		log.warn("traceId={}, 数据不存在: {}", MDC.get(TraceIdFilter.TRACE_ID_KEY), msg);
		return build(response, HttpStatus.NOT_FOUND, AppRespCodeEnum.DATA_NOT_FOUND, msg);
	}

	/**
	 * 业务校验失败（内容类型不合法、合集与频道不一致、合集重名等）-> 400，msg 透传业务文案
	 * <p>
	 * 用 400 而不是 200：管理端 axios 响应拦截器对「HTTP 200 且 code!=0」会按 responseURL 重定向，
	 * 与本项目的相对路径 POST（'./xxx'）不兼容；400 与既有参数校验失败（MethodArgumentNotValidException）保持一致。
	 */
	@ExceptionHandler(value = BusinessException.class)
	public ResponseEntity<RespVO<Void>> handleBusiness(BusinessException exception,
													   HttpServletResponse response) {
		String msg = exception.getMessage();
		log.warn("traceId={}, 业务校验失败: {}", MDC.get(TraceIdFilter.TRACE_ID_KEY), msg);
		return build(response, HttpStatus.BAD_REQUEST, RespCodeEnum.ERROR, msg);
	}

	/**
	 * 静态资源/路由不存在：保留原有重定向逻辑
	 */
	@ExceptionHandler(value = NoResourceFoundException.class)
	public void handleNoResourceFound(NoResourceFoundException exception,
									  HttpServletRequest request,
									  HttpServletResponse response) throws Exception {
		log.error("traceId={}, {}", MDC.get(TraceIdFilter.TRACE_ID_KEY), exception.getMessage(), exception);
		// 根据当前请求路径进行判断
		AntPathRequestMatcher antPathRequestMatcher = new AntPathRequestMatcher("/admin/**");
		// admin 后端请求
		SecurityContext context = SecurityContextHolder.getContext();
		if (antPathRequestMatcher.matches(request)
				&& Objects.nonNull(context)
				&& context.getAuthentication().isAuthenticated()) {
			this.redirectStrategy.sendRedirect(request, response, "/admin/404");
		} else {
			this.redirectStrategy.sendRedirect(request, response, "/");
		}
	}

	/**
	 * 其他未分类异常 -> 500
	 */
	@ExceptionHandler(value = Exception.class)
	public ResponseEntity<RespVO<Void>> handleException(Exception exception,
														HttpServletResponse response) {
		log.error("traceId={}, 服务器内部错误: {}", MDC.get(TraceIdFilter.TRACE_ID_KEY),
				exception.getMessage(), exception);
		return build(response, HttpStatus.INTERNAL_SERVER_ERROR, RespCodeEnum.ERROR, "服务器内部错误");
	}

	/**
	 * 统一构建响应：透传 traceId 到响应头，用 ResponseEntity 控制 HTTP 状态码，
	 * body 携带业务 codeEnum（供前端按 code 精确分流，而非匹配文案）
	 */
	private ResponseEntity<RespVO<Void>> build(HttpServletResponse response, HttpStatus status,
											   BaseRespResult codeEnum, String msg) {
		String traceId = MDC.get(TraceIdFilter.TRACE_ID_KEY);
		if (traceId != null && !traceId.isEmpty()) {
			response.setHeader(TraceIdFilter.TRACE_ID_HEADER, traceId);
		}
		return ResponseEntity.status(status).body(RespVO.errorWithErrorMsg(codeEnum, msg));
	}

}
