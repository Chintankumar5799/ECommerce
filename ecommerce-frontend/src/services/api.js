import axios from 'axios';

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || `http://${window.location.hostname}:8081/api`;

const api = axios.create({
  baseURL: API_BASE_URL,
});

// Interceptor for Auth (Adding Token)
api.interceptors.request.use((config) => {
  const token = localStorage.getItem('accessToken');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

// Interceptor for Auto-Refresh Token on 401
api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const originalRequest = error.config;
    
    // If error is 401 Unauthorized and we haven't already retried this request
    if (error.response?.status === 401 && !originalRequest._retry) {
      originalRequest._retry = true;
      try {
        const refreshToken = localStorage.getItem('refreshToken');
        if (!refreshToken) throw new Error("No refresh token");

        // Call the backend refresh endpoint
        const response = await axios.post(`${API_BASE_URL}/auth/refresh`, { refreshToken });
        
        // Save the new access token
        const newAccessToken = response.data.accessToken;
        localStorage.setItem('accessToken', newAccessToken);
        
        // Update the failed request's header and retry it
        originalRequest.headers.Authorization = `Bearer ${newAccessToken}`;
        return api(originalRequest);
      } catch (refreshError) {
        // If refresh fails (e.g., refresh token expired), log the user out
        localStorage.removeItem('accessToken');
        localStorage.removeItem('refreshToken');
        localStorage.removeItem('userId');
        window.location.href = '/login';
        return Promise.reject(refreshError);
      }
    }
    return Promise.reject(error);
  }
);

export const authService = {
  login: (credentials) => api.post('/auth/login', credentials),
  register: (userData) => api.post('/auth/register', userData),
};

export const addressService = {
  getAddresses: () => api.get('/auth/addresses'),
  addAddress: (addressData) => api.post('/auth/addresses', addressData),
  deleteAddress: (id) => api.delete(`/auth/addresses/${id}`),
};

export const productService = {
  getCategories: () => api.get('/category/v1/getCategory'),
  getProductsBySubCategoryId: (subId) => api.get(`/product/v1/getProductBySubCategory?subCategoryId=${subId}`),
  getProductVariants: (productId) => api.get(`/product/v1/getProductVariant?productId=${productId}`),
  filterProducts: (params) => {
    const query = new URLSearchParams(params).toString();
    return api.post(`/product/v1/filter?${query}`);
  },
  buyProduct: (variantId, quantity) =>
    api.post(`/product/v1/buyProduct?variantId=${variantId}&quantity=${quantity}`),
};

export const cartService = {
  addToCart: (userId, variantId, quantity) =>
    api.post(`/cart/v1/addToCart?variantId=${variantId}&quantity=${quantity}`),
  addToWishlist: (userId, variantId, quantity) =>
    api.post(`/cart/v1/wishlist?variantId=${variantId}`),
  changeStatus: (userId, variantId) =>
    api.put(`/cart/v1/changeStatus?variantId=${variantId}`),
  getCart: (userId) => api.get(`/cart/v1/getCart?page=0&size=100`),
  getWishlist: (userId) => api.get(`/cart/v1/getWishlist?page=0&size=100`),
  removeItem: (id) => api.delete(`/cart/v1/remove?variantId=${id}`),
};

export const paymentService = {
  createPaymentIntent: (data) => api.post(`/payment/create-payment-intent`, data)
};

export const orderService = {
  createOrderFromCart: (addressId) => api.post(`/order/createFromCart?addressId=${addressId}`),
  orderHistory: () => api.get(`/order/v1/orderHistory`),
  confirmOrder: (userId, paymentIntentId) => 
    api.post(`/order/v1/confirm?paymentIntentId=${paymentIntentId}`),
  downloadInvoice: (orderId) => api.get(`/order/v1/invoice?orderId=${orderId}`, { responseType: 'blob' }),
};

export const aiService = {
  chat: (message, userId) => api.post('/ai/chat', { message, userId }),
  recommend: (prompt) => api.post('/ai/recommend', { prompt }),
};

export const sellerService = {
  getDashboard: () => api.get(`/seller/dashboard`),
  registerSeller: (userData) => api.post(`/admin/sellerRegister`, userData)
};

export default api;
