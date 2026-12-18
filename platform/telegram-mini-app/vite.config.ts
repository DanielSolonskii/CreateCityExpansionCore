import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';
export default defineConfig({plugins:[react()],base:'/companion/',server:{port:1430,proxy:{'/api':{target:'http://127.0.0.1:8080',changeOrigin:false}}},test:{environment:'jsdom'}});
