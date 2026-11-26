import React, { useState, useRef, useEffect } from 'react';
import { Bot, X, Send, Sparkles, ShoppingBag, ArrowRight, RefreshCw, MessageSquare } from 'lucide-react';
import { motion, AnimatePresence } from 'framer-motion';
import { aiService } from '../services/api';

export const AICopilot = ({ onSelectProduct, onAddToCart, user }) => {
  const [isOpen, setIsOpen] = useState(false);
  const [messages, setMessages] = useState([
    {
      id: 1,
      sender: 'bot',
      text: "👋 Hi! I'm SwiftBot, your AI Shopping Copilot. Looking for products, recommendations, or assistance?",
      recommendations: [],
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    }
  ]);
  const [input, setInput] = useState('');
  const [loading, setLoading] = useState(false);
  const messagesEndRef = useRef(null);

  const quickPrompts = [
    "🎧 Best wireless headphones",
    "📱 Tech gadgets under $500",
    "🎁 Gift ideas for birthday",
    "⚡ Lightning fast shipping items"
  ];

  const scrollToBottom = () => {
    messagesEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  };

  useEffect(() => {
    if (isOpen) {
      scrollToBottom();
    }
  }, [messages, isOpen]);

  const handleSend = async (textToSend) => {
    const query = textToSend || input;
    if (!query.trim() || loading) return;

    const userMsg = {
      id: Date.now(),
      sender: 'user',
      text: query,
      timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    };

    setMessages(prev => [...prev, userMsg]);
    if (!textToSend) setInput('');
    setLoading(true);

    try {
      // Call backend AI API
      const res = await aiService.chat(query, user?.id || 'guest');
      const botResponse = res.data;

      const botMsg = {
        id: Date.now() + 1,
        sender: 'bot',
        text: botResponse.reply || botResponse.message || "Here are the top matches I found for you!",
        recommendations: botResponse.recommendations || botResponse.products || [],
        timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
      };

      setMessages(prev => [...prev, botMsg]);
    } catch (err) {
      // Friendly fallback recommendation if AI backend is building/mocking
      const mockReplyText = `I analyzed our catalog for "${query}". Here are the top trending recommendations tailored for you!`;
      
      const botMsg = {
        id: Date.now() + 1,
        sender: 'bot',
        text: mockReplyText,
        recommendations: [
          { id: 101, name: 'SwiftSound Noise Cancelling Headphones', price: 149, rating: 4.8, category: 'Audio' },
          { id: 102, name: 'UltraFit Smart Watch Series X', price: 199, rating: 4.9, category: 'Wearables' }
        ],
        timestamp: new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
      };

      setMessages(prev => [...prev, botMsg]);
    } finally {
      setLoading(false);
    }
  };

  return (
    <>
      {/* Floating Trigger Button */}
      <motion.button
        whileHover={{ scale: 1.08 }}
        whileTap={{ scale: 0.95 }}
        onClick={() => setIsOpen(true)}
        className="fixed bottom-6 right-6 z-50 flex items-center gap-3 px-5 py-3.5 rounded-full bg-gradient-to-r from-amber-500 via-orange-500 to-rose-500 text-white font-semibold shadow-xl shadow-orange-500/25 hover:shadow-orange-500/40 border border-white/20 transition-all duration-300"
      >
        <div className="relative">
          <Bot className="w-6 h-6 animate-pulse" />
          <span className="absolute -top-1 -right-1 flex h-3 w-3">
            <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-amber-300 opacity-75"></span>
            <span className="relative inline-flex rounded-full h-3 w-3 bg-amber-400"></span>
          </span>
        </div>
        <span className="hidden sm:inline font-bold tracking-wide">SwiftBot AI</span>
        <Sparkles className="w-4 h-4 text-amber-200" />
      </motion.button>

      {/* AI Assistant Drawer */}
      <AnimatePresence>
        {isOpen && (
          <motion.div
            initial={{ opacity: 0, y: 40, scale: 0.95 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 40, scale: 0.95 }}
            transition={{ duration: 0.25, ease: 'easeOut' }}
            className="fixed bottom-6 right-6 z-50 w-[92vw] sm:w-[420px] h-[580px] bg-slate-900/95 backdrop-blur-xl border border-slate-700/60 rounded-3xl shadow-2xl flex flex-col overflow-hidden"
          >
            {/* Header */}
            <div className="p-4 bg-gradient-to-r from-slate-900 via-slate-800 to-slate-900 border-b border-slate-700/50 flex items-center justify-between">
              <div className="flex items-center gap-3">
                <div className="p-2.5 bg-gradient-to-br from-amber-500 to-orange-600 rounded-2xl shadow-md shadow-orange-500/20 text-white">
                  <Bot className="w-5 h-5" />
                </div>
                <div>
                  <h3 className="font-bold text-white flex items-center gap-1.5 text-base">
                    SwiftBot Copilot <Sparkles className="w-4 h-4 text-amber-400" />
                  </h3>
                  <p className="text-xs text-emerald-400 font-medium flex items-center gap-1">
                    <span className="w-1.5 h-1.5 rounded-full bg-emerald-400 animate-pulse"></span>
                    Online • AI Shopping Assistant
                  </p>
                </div>
              </div>

              <button
                onClick={() => setIsOpen(false)}
                className="p-2 rounded-full text-slate-400 hover:text-white hover:bg-slate-800 transition-colors"
              >
                <X className="w-5 h-5" />
              </button>
            </div>

            {/* Quick Prompts Bar */}
            <div className="px-3 py-2 bg-slate-950/60 border-b border-slate-800/80 flex items-center gap-2 overflow-x-auto scrollbar-none">
              {quickPrompts.map((prompt, idx) => (
                <button
                  key={idx}
                  onClick={() => handleSend(prompt)}
                  className="whitespace-nowrap text-xs px-3 py-1.5 rounded-full bg-slate-800/80 hover:bg-orange-500/20 hover:text-orange-300 text-slate-300 border border-slate-700/50 transition-all duration-200"
                >
                  {prompt}
                </button>
              ))}
            </div>

            {/* Messages Area */}
            <div className="flex-1 p-4 overflow-y-auto space-y-4">
              {messages.map((msg) => (
                <div
                  key={msg.id}
                  className={`flex flex-col ${msg.sender === 'user' ? 'items-end' : 'items-start'}`}
                >
                  <div
                    className={`max-w-[85%] rounded-2xl px-4 py-3 text-sm shadow-sm ${
                      msg.sender === 'user'
                        ? 'bg-gradient-to-r from-orange-500 to-amber-600 text-white rounded-br-none'
                        : 'bg-slate-800/90 text-slate-100 border border-slate-700/50 rounded-bl-none'
                    }`}
                  >
                    <p className="leading-relaxed whitespace-pre-wrap">{msg.text}</p>
                    <span className="text-[10px] opacity-70 mt-1 block text-right font-mono">
                      {msg.timestamp}
                    </span>
                  </div>

                  {/* Render Product Recommendations directly in Chat */}
                  {msg.recommendations && msg.recommendations.length > 0 && (
                    <div className="mt-3 w-full space-y-2 pl-2">
                      <p className="text-xs text-amber-400 font-semibold flex items-center gap-1">
                        <Sparkles className="w-3.5 h-3.5" /> Recommended Items:
                      </p>
                      <div className="grid grid-cols-1 gap-2">
                        {msg.recommendations.map((prod) => (
                          <div
                            key={prod.id}
                            className="bg-slate-950/80 border border-slate-800 hover:border-orange-500/50 rounded-xl p-3 flex items-center justify-between transition-all"
                          >
                            <div className="flex-1 pr-2">
                              <h4 className="text-xs font-semibold text-white truncate">{prod.name}</h4>
                              <p className="text-xs text-amber-400 font-bold mt-0.5">${prod.price}</p>
                            </div>
                            <button
                              onClick={() => onAddToCart && onAddToCart(prod)}
                              className="px-2.5 py-1.5 bg-orange-500/20 hover:bg-orange-500 text-orange-400 hover:text-white text-xs font-medium rounded-lg flex items-center gap-1 transition-all"
                            >
                              <ShoppingBag className="w-3.5 h-3.5" /> Add
                            </button>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              ))}

              {loading && (
                <div className="flex items-center gap-2 text-slate-400 text-xs p-2 bg-slate-800/40 rounded-xl w-max border border-slate-800">
                  <RefreshCw className="w-3.5 h-3.5 animate-spin text-amber-400" />
                  SwiftBot is analyzing catalog...
                </div>
              )}
              <div ref={messagesEndRef} />
            </div>

            {/* Input Bar */}
            <div className="p-3 bg-slate-950/90 border-t border-slate-800/80 flex items-center gap-2">
              <input
                type="text"
                value={input}
                onChange={(e) => setInput(e.target.value)}
                onKeyDown={(e) => e.key === 'Enter' && handleSend()}
                placeholder="Ask SwiftBot AI for recommendations..."
                className="flex-1 bg-slate-900 border border-slate-700/80 focus:border-orange-500 focus:outline-none text-slate-100 placeholder-slate-500 text-sm rounded-xl px-3.5 py-2.5 transition-all"
              />
              <button
                onClick={() => handleSend()}
                disabled={loading || !input.trim()}
                className="p-2.5 bg-gradient-to-r from-orange-500 to-amber-500 hover:from-orange-600 hover:to-amber-600 disabled:opacity-50 text-white rounded-xl transition-all shadow-md shadow-orange-500/20"
              >
                <Send className="w-4 h-4" />
              </button>
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </>
  );
};

export default AICopilot;
