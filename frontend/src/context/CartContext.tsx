import React, { createContext, useCallback, useContext, useMemo, useState } from 'react';
import type { OrderItemRequest, RestaurantResponse } from '../types/api';

const CART_KEY = 'tomato_cart_v1';

interface CartState {
  restaurant: RestaurantResponse | null;
  items: OrderItemRequest[];
}

interface CartContextValue {
  restaurant: RestaurantResponse | null;
  items: OrderItemRequest[];
  itemCount: number;
  subtotal: number;
  addItem: (restaurant: RestaurantResponse, item: OrderItemRequest) => void;
  updateQuantity: (itemName: string, delta: number) => void;
  removeItem: (itemName: string) => void;
  clearCart: () => void;
}

const CartContext = createContext<CartContextValue | null>(null);

function loadCart(): CartState {
  try {
    const raw = localStorage.getItem(CART_KEY);
    if (raw) return JSON.parse(raw) as CartState;
  } catch {
    // ignore storage errors
  }
  return { restaurant: null, items: [] };
}

export function CartProvider({ children }: { children: React.ReactNode }) {
  const [cart, setCart] = useState<CartState>(loadCart);

  const persist = useCallback((next: CartState) => {
    setCart(next);
    try {
      localStorage.setItem(CART_KEY, JSON.stringify(next));
    } catch {
      // ignore storage errors
    }
  }, []);

  const addItem = useCallback(
    (restaurant: RestaurantResponse, item: OrderItemRequest) => {
      setCart((prev) => {
        const sameRestaurant = prev.restaurant?.id === restaurant.id;
        const baseItems = sameRestaurant ? [...prev.items] : [];
        const existingIdx = baseItems.findIndex(
          (i) => i.item_name.toLowerCase() === item.item_name.toLowerCase()
        );
        if (existingIdx >= 0) {
          baseItems[existingIdx] = {
            ...baseItems[existingIdx],
            quantity: Math.min(100, baseItems[existingIdx].quantity + item.quantity),
            unit_price: item.unit_price,
          };
        } else {
          baseItems.push({ ...item });
        }
        const next = { restaurant, items: baseItems };
        localStorage.setItem(CART_KEY, JSON.stringify(next));
        return next;
      });
    },
    []
  );

  const updateQuantity = useCallback(
    (itemName: string, delta: number) => {
      setCart((prev) => {
        const nextItems = prev.items
          .map((i) =>
            i.item_name === itemName ? { ...i, quantity: i.quantity + delta } : i
          )
          .filter((i) => i.quantity > 0);
        const next = {
          restaurant: nextItems.length > 0 ? prev.restaurant : null,
          items: nextItems,
        };
        localStorage.setItem(CART_KEY, JSON.stringify(next));
        return next;
      });
    },
    []
  );

  const removeItem = useCallback((itemName: string) => {
    setCart((prev) => {
      const nextItems = prev.items.filter((i) => i.item_name !== itemName);
      const next = {
        restaurant: nextItems.length > 0 ? prev.restaurant : null,
        items: nextItems,
      };
      localStorage.setItem(CART_KEY, JSON.stringify(next));
      return next;
    });
  }, []);

  const clearCart = useCallback(() => {
    persist({ restaurant: null, items: [] });
  }, [persist]);

  const itemCount = useMemo(
    () => cart.items.reduce((sum, i) => sum + i.quantity, 0),
    [cart.items]
  );

  const subtotal = useMemo(
    () => cart.items.reduce((sum, i) => sum + i.unit_price * i.quantity, 0),
    [cart.items]
  );

  return (
    <CartContext.Provider
      value={{
        restaurant: cart.restaurant,
        items: cart.items,
        itemCount,
        subtotal,
        addItem,
        updateQuantity,
        removeItem,
        clearCart,
      }}
    >
      {children}
    </CartContext.Provider>
  );
}

export function useCart(): CartContextValue {
  const ctx = useContext(CartContext);
  if (!ctx) throw new Error('useCart must be used inside CartProvider');
  return ctx;
}
