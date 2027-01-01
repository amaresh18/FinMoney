# Root Dockerfile for Google Cloud Run continuous deployment of the Merchant247 static-IP proxy
FROM node:20-alpine
WORKDIR /app
COPY backend/merchant247-proxy/package.json ./
RUN npm install --omit=dev
COPY backend/merchant247-proxy/auth.js backend/merchant247-proxy/server.js backend/merchant247-proxy/walletUpi.js backend/merchant247-proxy/razorpayPg.js backend/merchant247-proxy/contract.js backend/merchant247-proxy/legal.js ./
COPY shared/api-contract/finmoney_contract.json ./shared/api-contract/finmoney_contract.json
ENV NODE_ENV=production
EXPOSE 8080
CMD ["npm", "start"]
