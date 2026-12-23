export type UserRole = 'CUSTOMER' | 'RESTAURANT' | 'RIDER' | 'ADMIN';

export type OrderStatus =
  | 'PLACED'
  | 'ACCEPTED'
  | 'READY'
  | 'PICKED_UP'
  | 'DELIVERED'
  | 'CANCELLED';

export interface ApiErrorResponse {
  timestamp?: string;
  status: number;
  error?: string;
  message?: string;
  path?: string;
  details?: string[];
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  expiresIn: number;
  userId: string;
  actorId: string | null;
  name: string;
  email: string;
  role: UserRole;
}

export interface MeResponse {
  userId: string;
  actorId: string | null;
  name: string;
  email: string;
  role: UserRole;
  createdAt: string;
}

export interface RegisterRequest {
  name: string;
  email: string;
  password: string;
  role: UserRole;
  phone?: string;
  restaurant_name?: string;
  address?: string;
  latitude?: number;
  longitude?: number;
  capacity?: number;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface RestaurantResponse {
  id: string;
  name: string;
  address: string;
  latitude: number;
  longitude: number;
  active: boolean;
}

export interface OrderItemRequest {
  item_name: string;
  quantity: number;
  unit_price: number;
}

export interface CreateOrderRequest {
  restaurant_id: string;
  items: OrderItemRequest[];
  delivery_latitude: number;
  delivery_longitude: number;
  delivery_address: string;
}

export interface OrderItemResponse {
  id: string;
  item_name: string;
  quantity: number;
  unit_price: number;
}

export interface OrderResponse {
  id: string;
  status: OrderStatus;
  total: number;
  customer_id: string;
  restaurant_id: string;
  rider_id: string | null;
  delivery_latitude: number;
  delivery_longitude: number;
  delivery_address: string;
  payment_completed_at: string | null;
  accepted_at: string | null;
  ready_at: string | null;
  picked_up_at: string | null;
  delivered_at: string | null;
  cancelled_at: string | null;
  cancellation_reason: string | null;
  items: OrderItemResponse[];
  created_at: string;
  updated_at: string;
}

export interface UpdateOrderStatusRequest {
  status: OrderStatus;
  reason?: string;
}

export interface OfferItem {
  offer_id: string;
  order_id: string;
}

export interface OffersListResponse {
  offers: OfferItem[];
}

export interface OfferActionResponse {
  offer_id: string;
  order_id: string;
  rider_id: string;
  status: string;
  responded_at: string;
}

export interface RiderLocationUpdateRequest {
  latitude: number;
  longitude: number;
  heading?: number;
  speed?: number;
}

export interface SupportAskRequest {
  question: string;
  order_id: string;
}

export interface SupportResponse {
  order_id: string;
  answer: string;
  order_status: string;
  delay_category: string | null;
  source: string;
  tools_used: string[];
  data: Record<string, unknown>;
}

export interface AdminMetricsResponse {
  orders_by_status: Record<OrderStatus, number>;
  unassigned_ready_orders: number;
  online_riders: number;
  offline_riders: number;
  demand_to_rider_ratio: number;
  surge_multiplier: number;
  offers_by_status: Record<string, number>;
  outbox_pending: number;
  outbox_failed: number;
  active_sse_streams: number;
}

export interface PaymentWebhookResponse {
  status?: string;
  event_id?: string;
  order_id?: string;
  duplicate?: boolean;
  [key: string]: unknown;
}

export interface EvalActorsRequest {
  riders: number;
  restaurants: number;
  customers: number;
  near: { lat: number; lng: number };
  rider_capacity?: number;
}

export interface EvalActorsResponse {
  riders: Array<{ id: string; token: string; capacity: number }>;
  restaurants: Array<{ id: string; token: string }>;
  customers: Array<{ id: string; token: string }>;
}

export interface StoredSession {
  token: string;
  userId: string;
  actorId: string | null;
  name: string;
  email: string;
  role: UserRole;
  label?: string;
}

export interface TrackingEventItem {
  id: string;
  event: string;
  timestamp: string;
  data: Record<string, unknown>;
}
