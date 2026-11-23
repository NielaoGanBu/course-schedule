// 极简 HTTP 会话：自己处理重定向和 cookie，因为登录要跨 jwgl / ehall / ids6 三个域名。

const UA =
  'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36';

export class UpstreamError extends Error {
  constructor(message, { code = 'UPSTREAM', status = 502 } = {}) {
    super(message);
    this.code = code;
    this.status = status;
  }
}

// RFC 6265 5.1.4：没有 Path 属性时，取请求路径最后一个 / 之前的部分
function defaultPath(pathname) {
  if (!pathname.startsWith('/')) return '/';
  const i = pathname.lastIndexOf('/');
  return i <= 0 ? '/' : pathname.slice(0, i);
}

function pathMatches(reqPath, cookiePath) {
  if (reqPath === cookiePath) return true;
  if (!reqPath.startsWith(cookiePath)) return false;
  return cookiePath.endsWith('/') || reqPath[cookiePath.length] === '/';
}

export class Session {
  constructor({ timeoutMs = 15000, maxRedirects = 10 } = {}) {
    this.cookies = []; // { name, value, domain, hostOnly }
    this.timeoutMs = timeoutMs;
    this.maxRedirects = maxRedirects;
  }

  cookieHeader(url) {
    const { hostname: host, pathname } = new URL(url);
    return this.cookies
      .filter((c) => (c.hostOnly ? host === c.domain : host === c.domain || host.endsWith('.' + c.domain)))
      .filter((c) => pathMatches(pathname, c.path))
      .sort((a, b) => b.path.length - a.path.length) // 路径更具体的排前面，和浏览器一致
      .map((c) => `${c.name}=${c.value}`)
      .join('; ');
  }

  storeCookies(url, res) {
    const { hostname: host, pathname } = new URL(url);
    for (const raw of res.headers.getSetCookie()) {
      const [pair, ...attrs] = raw.split(';');
      const eq = pair.indexOf('=');
      if (eq < 1) continue;
      const name = pair.slice(0, eq).trim();
      const value = pair.slice(eq + 1).trim();
      let domain = host;
      let hostOnly = true;
      let path = defaultPath(pathname);
      let expired = false;
      for (const a of attrs) {
        const i = a.indexOf('=');
        const key = (i < 0 ? a : a.slice(0, i)).trim().toLowerCase();
        const v = i < 0 ? '' : a.slice(i + 1).trim();
        if (key === 'domain' && v) {
          const d = v.replace(/^\./, '').toLowerCase();
          if (host === d || host.endsWith('.' + d)) {
            domain = d;
            hostOnly = false;
          }
        } else if (key === 'path' && v.startsWith('/')) {
          path = v;
        } else if (key === 'max-age' && Number(v) <= 0) {
          expired = true;
        } else if (key === 'expires' && Date.parse(v) < Date.now()) {
          expired = true;
        }
      }
      this.cookies = this.cookies.filter((c) => !(c.name === name && c.domain === domain && c.path === path));
      if (!expired) this.cookies.push({ name, value, domain, hostOnly, path });
    }
  }

  /** 调试用：只列 cookie 名、域和路径，不含值 */
  describeCookies() {
    return this.cookies.map((c) => `${c.name}@${c.domain}${c.path}`);
  }

  /**
   * 发请求并跟随重定向。返回 { res, url, text, chain }，chain 是途经的所有地址。
   */
  async request(url, { method = 'GET', form, headers = {} } = {}) {
    const chain = [];
    let current = url;
    let body = form ? new URLSearchParams(form).toString() : undefined;
    for (let i = 0; i <= this.maxRedirects; i++) {
      chain.push(current);
      const h = { 'User-Agent': UA, Accept: '*/*', ...headers };
      const cookie = this.cookieHeader(current);
      if (cookie) h.Cookie = cookie;
      if (body !== undefined) h['Content-Type'] = 'application/x-www-form-urlencoded; charset=UTF-8';
      let res;
      try {
        res = await fetch(current, {
          method,
          headers: h,
          body,
          redirect: 'manual',
          signal: AbortSignal.timeout(this.timeoutMs),
        });
      } catch (err) {
        throw new UpstreamError(`连接学校服务器失败：${err.cause?.code || err.name}`, { code: 'NETWORK' });
      }
      this.storeCookies(current, res);
      const location = res.headers.get('location');
      if (res.status >= 300 && res.status < 400 && location) {
        await res.arrayBuffer();
        current = new URL(location, current).toString();
        // 303 以及 302 后的 POST 都按浏览器行为改成 GET
        if (res.status !== 307 && res.status !== 308) {
          method = 'GET';
          body = undefined;
        }
        continue;
      }
      const text = await res.text();
      // 学校防火墙（DPTECH）对 http 请求返回一段 JS，把地址改成 https 再跳；浏览器会执行它，这里手动照做
      if (current.startsWith('http://') && text.length < 2000 && /targetProtocol\s*=\s*["']https:["']/.test(text)) {
        current = 'https://' + current.slice('http://'.length);
        method = 'GET';
        body = undefined;
        continue;
      }
      return { res, url: current, text, chain };
    }
    throw new UpstreamError('重定向次数过多', { code: 'REDIRECT_LOOP' });
  }
}
