import { request } from '../request';

/**
 * Login
 *
 * @param username User name
 * @param password Password
 */
export function fetchLogin(username: string, password: string) {
  return request<Api.Auth.LoginToken>({
    url: '/users/login',
    method: 'post',
    data: {
      username,
      password
    }
  });
}

export function fetchLogout() {
  return request({ url: '/users/logout', method: 'post' });
}

export function fetchRegister(username: string, password: string, inviteCode?: string) {
  return request({
    url: '/users/register',
    method: 'post',
    data: {
      username,
      password,
      inviteCode
    }
  });
}

/** Get user info */
export function fetchGetUserInfo() {
  return request<Api.Auth.UserInfo>({ url: '/users/me' });
}

/**
 * Refresh token
 *
 * @param refreshToken Refresh token
 */
export function fetchRefreshToken(refreshToken: string) {
  return request<Api.Auth.LoginToken>({
    url: '/auth/refreshToken',
    method: 'post',
    data: {
      refreshToken
    }
  });
}

/**
 * return custom backend error
 *
 * @param code error code
 * @param msg error message
 */
export function fetchCustomBackendError(code: string, msg: string) {
  return request({ url: '/auth/error', params: { code, msg } });
}

export interface WechatChallenge {
  challengeId: string;
  pollToken: string;
  qrImageDataUrl: string;
  expiresIn: number;
}

export function fetchWechatConfig() {
  return request<{ enabled: boolean }>({ url: '/auth/wechat/config' });
}

export function fetchWechatChallenge() {
  return request<WechatChallenge>({ url: '/auth/wechat/challenges', method: 'post' });
}

export function fetchWechatStatus(challengeId: string, pollToken: string) {
  return request<{ status: string; expiresIn: number }>({
    url: '/auth/wechat/poll',
    method: 'post',
    data: { challengeId, pollToken }
  });
}

export function fetchWechatExchange(challengeId: string, pollToken: string) {
  return request<Api.Auth.LoginToken>({
    url: '/auth/wechat/exchange',
    method: 'post',
    data: { challengeId, pollToken }
  });
}

export function fetchRedeemInviteBenefit(code: string) {
  return request<{ llmTokens: number; embeddingTokens: number }>({
    url: '/users/invite-benefit',
    method: 'post',
    data: { code }
  });
}
