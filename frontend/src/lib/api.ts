import type {
  AdminMetricsResponse,
  ApiErrorResponse,
  AuthResponse,
  CreateOrderRequest,
  EvalActorsRequest,
  EvalActorsResponse,
  LoginRequest,
  MeResponse,
  OfferActionResponse,
  OffersListResponse,
  OrderResponse,
  PaymentWebhookResponse,
  RegisterRequest,
  RestaurantResponse,
  RiderLocationUpdateRequest,
  SupportAskRequest,
  SupportResponse,
  UpdateOrderStatusRequest,
} from '../types/api';
import { signWebhookPayload } from './crypto';

export const API_BASE_URL = (
  import.meta.env.VITE_API_BASE_URL ||
  import.meta.env.VITE_API_URL ||
  import.meta.env.NEXT_PUBLIC_API_URL ||
  'http://localhost:8080'
).replace(/\/$/, '');

export const API_URL = API_BASE_URL;

export class ApiError extends Error {
  status: number;
  code?: string;
  details?: string[];

  constructor(status: number, message: string, code?: string, details?: string[]) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.details = details;
  }
}

async function request<T>(
  path: string,
  options: RequestInit & { token?: string | null; extraHeaders?: Record<string, string> } = {}
): Promise<{ data: T; headers: Headers; status: number }> {
  const { token, extraHeaders, headers, ...rest } = options;
  const reqHeaders = new Headers(headers);

  if (rest.body && !reqHeaders.has('Content-Type')) {
    reqHeaders.set('Content-Type', 'application/json');
  }
  if (token) {
    reqHeaders.set('Authorization', `Bearer ${token}`);
  }
  if (extraHeaders) {
    for (const [k, v] of Object.entries(extraHeaders)) {
      reqHeaders.set(k, v);
    }
  }

  let res: Response;
  try {
    res = await fetch(`${API_BASE_URL}${path}`, {
      ...rest,
      headers: reqHeaders,
    });
  } catch {
    throw new ApiError(
      0,
      `Cannot reach the Tomato backend API at ${API_BASE_URL}. Please check that the server is running and CORS is allowed.`,
      'NETWORK_ERROR'
    );
  }

  const text = await res.text();
  let parsed: unknown = null;
  if (text) {
    try {
      parsed = JSON.parse(text);
    } catch {
      parsed = text;
    }
  }

  if (!res.ok) {
    const errBody = (parsed && typeof parsed === 'object' ? parsed : {}) as Partial<ApiErrorResponse>;
    const detailSuffix =
      Array.isArray(errBody.details) && errBody.details.length > 0
        ? ` (${errBody.details.join(', ')})`
        : '';

    // Notify AuthContext immediately whenever an authenticated API call gets rejected with 401
    if (
      res.status === 401 &&
      token &&
      !path.startsWith('/api/auth/login') &&
      !path.startsWith('/api/auth/register')
    ) {
      window.dispatchEvent(new CustomEvent('tomato:auth-invalid', { detail: { token, path } }));
    }

    throw new ApiError(
      res.status,
      (errBody.message || errBody.error || `Request failed with HTTP ${res.status}`) + detailSuffix,
      errBody.error,
      errBody.details
    );
  }

  return { data: parsed as T, headers: res.headers, status: res.status };
}

export const api = {
  // Health
  async health(): Promise<{ status: string; [key: string]: unknown }> {
    const { data } = await request<{ status: string; [key: string]: unknown }>('/actuator/health');
    return data;
  },

  // Auth
  async register(body: RegisterRequest): Promise<AuthResponse> {
    const { data } = await request<AuthResponse>('/api/auth/register', {
      method: 'POST',
      body: JSON.stringify(body),
    });
    return data;
  },

  async login(body: LoginRequest): Promise<AuthResponse> {
    const { data } = await request<AuthResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify(body),
    });
    return data;
  },

  async me(token: string): Promise<MeResponse> {
    const { data } = await request<MeResponse>('/api/auth/me', { token });
    return data;
  },

  // Restaurants
  async listRestaurants(params?: { lat?: number; lng?: number; radiusKm?: number }): Promise<RestaurantResponse[]> {
    const sp = new URLSearchParams();
    if (params?.lat !== undefined && params?.lng !== undefined) {
      sp.set('lat', String(params.lat));
      sp.set('lng', String(params.lng));
      if (params.radiusKm !== undefined) sp.set('radiusKm', String(params.radiusKm));
    }
    const qs = sp.toString();
    const { data } = await request<RestaurantResponse[]>(`/api/restaurants${qs ? `?${qs}` : ''}`);
    return data;
  },

  async getRestaurant(id: string): Promise<RestaurantResponse> {
    const { data } = await request<RestaurantResponse>(`/api/restaurants/${id}`);
    return data;
  },

  // Orders
  async createOrder(
    token: string,
    body: CreateOrderRequest,
    idempotencyKey?: string
  ): Promise<{ order: OrderResponse; replayed: boolean }> {
    const { data, headers } = await request<OrderResponse>('/api/orders', {
      method: 'POST',
      token,
      body: JSON.stringify(body),
      extraHeaders: idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined,
    });
    return {
      order: data,
      replayed: headers.get('X-Idempotency-Replayed') === 'true',
    };
  },

  async listOrders(token: string): Promise<OrderResponse[]> {
    const { data } = await request<OrderResponse[]>('/api/orders', { token });
    return data;
  },

  async getOrder(token: string, orderId: string): Promise<OrderResponse> {
    const { data } = await request<OrderResponse>(`/api/orders/${orderId}`, { token });
    return data;
  },

  async updateOrderStatus(
    token: string,
    orderId: string,
    body: UpdateOrderStatusRequest
  ): Promise<OrderResponse> {
    const { data } = await request<OrderResponse>(`/api/orders/${orderId}/status`, {
      method: 'POST',
      token,
      body: JSON.stringify(body),
    });
    return data;
  },

  // Rider Location & Offers
  async updateRiderLocation(
    token: string,
    riderId: string,
    body: RiderLocationUpdateRequest
  ): Promise<Record<string, unknown>> {
    const { data } = await request<Record<string, unknown>>(`/api/riders/${riderId}/location`, {
      method: 'POST',
      token,
      body: JSON.stringify(body),
    });
    return data;
  },

  async listRiderOffers(token: string, riderId: string): Promise<OffersListResponse> {
    const { data } = await request<OffersListResponse>(`/api/riders/${riderId}/offers`, { token });
    return data;
  },

  async acceptOffer(token: string, riderId: string, offerId: string): Promise<OfferActionResponse> {
    const { data } = await request<OfferActionResponse>(
      `/api/riders/${riderId}/offers/${offerId}/accept`,
      { method: 'POST', token }
    );
    return data;
  },

  async rejectOffer(token: string, riderId: string, offerId: string): Promise<OfferActionResponse> {
    const { data } = await request<OfferActionResponse>(
      `/api/riders/${riderId}/offers/${offerId}/reject`,
      { method: 'POST', token }
    );
    return data;
  },

  // AI Support
  async askSupport(token: string, body: SupportAskRequest): Promise<SupportResponse> {
    const { data } = await request<SupportResponse>('/api/support/ask', {
      method: 'POST',
      token,
      body: JSON.stringify(body),
    });
    return data;
  },

  // Admin
  async getAdminMetrics(token: string): Promise<AdminMetricsResponse> {
    const { data } = await request<AdminMetricsResponse>('/api/admin/metrics', { token });
    return data;
  },

  // Signed Payment Webhook Tester
  async sendSignedPaymentWebhook(
    secret: string,
    eventId: string,
    orderId: string,
    amount: number
  ): Promise<PaymentWebhookResponse> {
    const rawBody = JSON.stringify({
      id: eventId,
      type: 'payment.succeeded',
      data: {
        order_id: orderId,
        amount: Number(amount.toFixed(2)),
      },
    });
    const { signatureHeader } = await signWebhookPayload(secret, rawBody);
    const { data } = await request<PaymentWebhookResponse>('/api/payments/webhook', {
      method: 'POST',
      body: rawBody,
      extraHeaders: { 'X-Signature': signatureHeader },
    });
    return data;
  },

  // Eval Actors Provisioning (only when EVAL_ENABLED=true)
  async createEvalActors(body: EvalActorsRequest): Promise<EvalActorsResponse> {
    const { data } = await request<EvalActorsResponse>('/api/eval/actors', {
      method: 'POST',
      body: JSON.stringify(body),
    });
    return data;
  },
};
