import React, { useState } from 'react';
import { Bot, Send, Sparkles, Wrench, ChevronDown, ChevronUp } from 'lucide-react';
import { api } from '../lib/api';
import type { SupportResponse } from '../types/api';

interface ChatMessage {
  id: string;
  role: 'user' | 'assistant';
  text: string;
  meta?: SupportResponse;
  error?: boolean;
}

const QUICK_PROMPTS = [
  'Where is my order right now?',
  'Why is my order delayed?',
  'What is my estimated arrival time?',
  'Summarize my order timeline.',
];

export function SupportChatPanel({ orderId, token }: { orderId: string; token: string }) {
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [question, setQuestion] = useState('');
  const [loading, setLoading] = useState(false);
  const [expandedId, setExpandedId] = useState<string | null>(null);

  const send = async (q: string) => {
    const trimmed = q.trim();
    if (!trimmed || loading) return;

    const userMsg: ChatMessage = {
      id: `u-${Date.now()}`,
      role: 'user',
      text: trimmed,
    };
    setMessages((prev) => [...prev, userMsg]);
    setQuestion('');
    setLoading(true);

    try {
      const res = await api.askSupport(token, { question: trimmed, order_id: orderId });
      setMessages((prev) => [
        ...prev,
        {
          id: `a-${Date.now()}`,
          role: 'assistant',
          text: res.answer,
          meta: res,
        },
      ]);
    } catch (err) {
      setMessages((prev) => [
        ...prev,
        {
          id: `e-${Date.now()}`,
          role: 'assistant',
          text: err instanceof Error ? err.message : 'Unable to reach AI support right now.',
          error: true,
        },
      ]);
    } finally {
      setLoading(false);
    }
  };

  const onSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    send(question);
  };

  return (
    <div className="flex flex-col rounded-2xl border border-slate-200 bg-white shadow-card">
      <div className="flex items-center justify-between border-b border-slate-100 px-5 py-3.5">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-xl bg-tomato-50 text-tomato-600">
            <Bot className="h-4 w-4" />
          </div>
          <div>
            <h3 className="text-sm font-bold text-slate-900">AI Order Support</h3>
            <p className="text-[11px] text-slate-500">
              Grounded in real PostgreSQL &amp; Redis tool calls
            </p>
          </div>
        </div>
        <span className="inline-flex items-center gap-1 rounded-full bg-slate-100 px-2 py-0.5 text-[10px] font-bold uppercase tracking-wider text-slate-600">
          <Sparkles className="h-3 w-3 text-tomato-500" />
          Gemini / Grounded
        </span>
      </div>

      <div className="flex max-h-80 min-h-[200px] flex-col gap-3 overflow-y-auto p-4">
        {messages.length === 0 ? (
          <div className="my-auto text-center">
            <p className="text-xs font-medium text-slate-500">
              Ask anything about this order — live status, rider location, ETA, or delays.
            </p>
            <div className="mt-3 flex flex-wrap justify-center gap-1.5">
              {QUICK_PROMPTS.map((p) => (
                <button
                  key={p}
                  type="button"
                  onClick={() => send(p)}
                  className="rounded-full border border-slate-200 bg-slate-50 px-3 py-1 text-xs font-medium text-slate-700 transition hover:border-tomato-200 hover:bg-tomato-50 hover:text-tomato-700"
                >
                  {p}
                </button>
              ))}
            </div>
          </div>
        ) : (
          messages.map((m) => (
            <div
              key={m.id}
              className={`flex ${m.role === 'user' ? 'justify-end' : 'justify-start'}`}
            >
              <div
                className={`max-w-[88%] rounded-2xl px-3.5 py-2.5 text-sm ${
                  m.role === 'user'
                    ? 'bg-slate-900 text-white'
                    : m.error
                      ? 'border border-rose-200 bg-rose-50 text-rose-700'
                      : 'border border-slate-200 bg-slate-50 text-slate-800'
                }`}
              >
                <p className="whitespace-pre-wrap leading-relaxed">{m.text}</p>
                {m.meta && (
                  <div className="mt-2 border-t border-slate-200/70 pt-2">
                    <div className="flex flex-wrap items-center gap-1.5 text-[10px]">
                      <span className="rounded bg-white px-1.5 py-0.5 font-semibold text-slate-600 ring-1 ring-slate-200">
                        source: {m.meta.source}
                      </span>
                      {m.meta.delay_category && (
                        <span className="rounded bg-amber-50 px-1.5 py-0.5 font-semibold text-amber-700 ring-1 ring-amber-200">
                          delay: {m.meta.delay_category}
                        </span>
                      )}
                      {m.meta.tools_used?.map((tool) => (
                        <span
                          key={tool}
                          className="inline-flex items-center gap-1 rounded bg-indigo-50 px-1.5 py-0.5 font-mono font-medium text-indigo-700 ring-1 ring-indigo-200"
                        >
                          <Wrench className="h-2.5 w-2.5" />
                          {tool}
                        </span>
                      ))}
                    </div>
                    {m.meta.data && Object.keys(m.meta.data).length > 0 && (
                      <div className="mt-1.5">
                        <button
                          type="button"
                          onClick={() => setExpandedId(expandedId === m.id ? null : m.id)}
                          className="inline-flex items-center gap-1 text-[10px] font-semibold text-slate-500 hover:text-slate-700"
                        >
                          {expandedId === m.id ? (
                            <>
                              <ChevronUp className="h-3 w-3" /> Hide raw tool data
                            </>
                          ) : (
                            <>
                              <ChevronDown className="h-3 w-3" /> Inspect grounded data
                            </>
                          )}
                        </button>
                        {expandedId === m.id && (
                          <pre className="mt-1.5 max-h-36 overflow-auto rounded-lg bg-slate-900 p-2 font-mono text-[10px] text-emerald-300">
                            {JSON.stringify(m.meta.data, null, 2)}
                          </pre>
                        )}
                      </div>
                    )}
                  </div>
                )}
              </div>
            </div>
          ))
        )}
        {loading && (
          <div className="flex justify-start">
            <div className="rounded-2xl border border-slate-200 bg-slate-50 px-4 py-2.5 text-xs font-medium text-slate-500">
              Querying live order state…
            </div>
          </div>
        )}
      </div>

      <form onSubmit={onSubmit} className="flex items-center gap-2 border-t border-slate-100 p-3">
        <input
          type="text"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          placeholder="Ask about status, ETA, or delays…"
          className="flex-1 rounded-xl border border-slate-200 bg-slate-50 px-3.5 py-2 text-sm focus:border-tomato-400 focus:bg-white focus:outline-none focus:ring-2 focus:ring-tomato-100"
        />
        <button
          type="submit"
          disabled={loading || !question.trim()}
          className="inline-flex h-9 w-9 items-center justify-center rounded-xl bg-tomato-500 text-white shadow-sm transition hover:bg-tomato-600 disabled:opacity-50"
          aria-label="Send message"
        >
          <Send className="h-4 w-4" />
        </button>
      </form>
    </div>
  );
}
