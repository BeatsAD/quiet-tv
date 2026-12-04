import { DurableObject } from 'cloudflare:workers';

const WEATHER_ROUTE = /^\/weather\/v1\/current\/(-?\d{1,3}\.\d{2})\/(-?\d{1,3}\.\d{2})$/;
const QWEATHER_HOST = /^[a-z0-9-]+(?:\.[a-z0-9-]+)*\.qweatherapi\.com$/i;
const CACHE_SECONDS = 600;
const DAY_MS = 86_400_000;
const DAILY_UPSTREAM_LIMIT = 1000;

export class WeatherUpstreamQuota extends DurableObject {
  reserve() {
    const now = Date.now();
    const day = Math.floor(now / DAY_MS);
    const storage = this.ctx.storage;
    return storage.transactionSync(() => {
      const usage = storage.kv.get('usage');
      const count = usage?.day >= day ? usage.count : 0;
      if (count >= DAILY_UPSTREAM_LIMIT) {
        return Math.ceil(((Math.max(day, usage.day) + 1) * DAY_MS - now) / 1000);
      }
      storage.kv.put('usage', { day: Math.max(day, usage?.day ?? day), count: count + 1 });
      return 0;
    });
  }
}

function error(status, code, headers = {}) {
  return Response.json({ error: code }, {
    status,
    headers: { 'Cache-Control': 'no-store', ...headers },
  });
}

function clientResponse(data) {
  return new Response(data.body, {
    headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
  });
}

export default {
  async fetch(request, env, context) {
    const url = new URL(request.url);
    if (request.method !== 'GET') return error(405, 'method_not_allowed', { Allow: 'GET' });
    const route = WEATHER_ROUTE.exec(url.pathname);
    if (!route) return error(404, 'not_found');

    const lang = url.searchParams.get('lang');
    const latitude = Number(route[1]);
    const longitude = Number(route[2]);
    if (Math.abs(latitude) > 90 || Math.abs(longitude) > 180 ||
        (lang !== 'zh' && lang !== 'en') || [...url.searchParams].length !== 1) {
      return error(400, 'invalid_location');
    }

    const ip = request.headers.get('CF-Connecting-IP');
    if (!ip || env.WEATHER_PUBLIC_ENABLED !== 'true' &&
        !(env.WEATHER_PILOT_CLIENT_IPS || '').split(',').some(address => address.trim() === ip)) {
      return error(403, 'pilot_access_denied');
    }
    if (!QWEATHER_HOST.test(env.QWEATHER_HOST || '') || !/^[a-f0-9]{32}$/i.test(env.QWEATHER_API_KEY || '')) {
      return error(503, 'weather_unavailable');
    }

    const path = `/weather/v1/current/${latitude.toFixed(2)}/${longitude.toFixed(2)}?lang=${lang}`;
    const cacheKey = new Request(new URL(path + '&schema=4', url.origin));
    const cached = await caches.default.match(cacheKey);
    if (cached) return clientResponse(cached);

    const { success } = await env.WEATHER_RATE_LIMIT.limit({ key: ip });
    if (!success) return error(429, 'rate_limited', { 'Retry-After': '60' });
    try {
      const retryAfter = await env.WEATHER_QUOTA.getByName('qweather-upstream').reserve();
      if (retryAfter > 0) return error(429, 'weather_budget_exhausted', { 'Retry-After': String(retryAfter) });

      const response = await fetch(`https://${env.QWEATHER_HOST}${path}`, {
        headers: { Accept: 'application/json', 'X-QW-Api-Key': env.QWEATHER_API_KEY },
        redirect: 'manual',
        signal: AbortSignal.timeout(4500),
      });
      if (response.status === 429) return error(429, 'weather_rate_limited', { 'Retry-After': '60' });
      if (!response.ok) return error(502, 'weather_unavailable');
      const data = await response.json();
      const speed = data.wind?.speed, direction = data.wind?.direction?.degree, gust = data.windGust;
      const velocity = v => v?.unit === 'm/s' && Number.isFinite(v.value) && v.value >= 0 && v.value <= 150;
      const wind = {};
      if (velocity(speed)) wind.speed = { value: speed.value, unit: 'm/s' };
      if (Number.isFinite(direction) && direction >= 0 && direction <= 360) wind.direction = { degree: direction };
      const condition = data.condition;
      const temperature = data.temperature;
      const attributions = data.metadata?.attributions ?? [];
      if (typeof condition?.text !== 'string' || !condition.text.trim() || condition.text.length > 120 ||
          typeof condition.code !== 'string' || !/^\d{3}$/.test(condition.code) ||
          temperature?.unit !== '°C' || !Number.isFinite(temperature.value) ||
          !Array.isArray(attributions) || !attributions.every(value => typeof value === 'string')) {
        return error(502, 'invalid_weather_response');
      }

      const fraction = v => Number.isFinite(v) && v >= 0 && v <= 1;
      const observation = Date.parse(data.validTime);
      const result = Response.json({
        condition: { text: condition.text, code: condition.code },
        temperature: { value: temperature.value, unit: temperature.unit },
        ...(fraction(data.humidity) && { humidity: data.humidity }),
        ...(fraction(data.cloudCover) && { cloudCover: data.cloudCover }),
        ...(Object.keys(wind).length && { wind }),
        ...(velocity(gust) && { windGust: { value: gust.value, unit: 'm/s' } }),
        metadata: { attributions },
        ...(Number.isFinite(observation) && { observedAt: observation }),
      }, { headers: { 'Cache-Control': `max-age=${CACHE_SECONDS}` } });
      context.waitUntil(caches.default.put(cacheKey, result.clone()));
      return clientResponse(result);
    } catch {
      return error(502, 'weather_unavailable');
    }
  },
};
