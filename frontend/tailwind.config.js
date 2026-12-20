/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        cinema: {
          bg: '#090b10',
          surface: '#111521',
          elevated: '#181e2f',
          border: '#252d42',
          accent: '#e50914',
          accentHover: '#f6121d',
          gold: '#f59e0b',
        },
      },
      fontFamily: {
        sans: ['Inter', 'system-ui', '-apple-system', 'BlinkMacSystemFont', 'Segoe UI', 'Roboto', 'sans-serif'],
      },
      boxShadow: {
        screen: '0 12px 40px -6px rgba(229, 9, 20, 0.35)',
        card: '0 10px 30px -12px rgba(0, 0, 0, 0.7)',
      },
    },
  },
  plugins: [],
};
