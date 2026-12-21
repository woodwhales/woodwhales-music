package org.woodwhales.music.exception;

/**
 * 业务校验异常：用于把「可预期的业务错误」（内容类型不合法、合集与频道不一致、合集重名等）
 * 从「服务器内部错误(500)」中区分出来，由全局异常处理器转成 RespVO.error 返回给前端。
 *
 * @author woodwhales
 */
public class BusinessException extends RuntimeException {

	public BusinessException(String message) {
		super(message);
	}

}
