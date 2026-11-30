/** @type {import('tailwindcss').Config} */
export default {
  content: [
    './index.html',
    './src/**/*.{js,ts,jsx,tsx}',
  ],
  theme: {
    extend: {
      colors: {
        forest: {
          950: '#051812',
          900: '#0B2B22',
          800: '#123C2F',
          700: '#1A4D3C',
          600: '#285442',
          500: '#356A54',
        },
        ivory: {
          50:  '#FDFBF5',
          100: '#F5F1E3',
          200: '#EAE3CF',
          300: '#DDD5BB',
        },
        gold: {
          300: '#EDD9A3',
          400: '#DCC58D',
          500: '#C6A15B',
          600: '#A8843D',
          700: '#8A6A28',
        },
        charcoal: '#252B27',
      },
      fontFamily: {
        sans: ['Inter', 'system-ui', 'sans-serif'],
        display: ['Playfair Display', 'Georgia', 'serif'],
      },
      animation: {
        'pulse-slow': 'pulse 3s cubic-bezier(0.4, 0, 0.6, 1) infinite',
        'float': 'float 6s ease-in-out infinite',
        'float-delayed': 'float 6s ease-in-out 2s infinite',
      },
      keyframes: {
        float: {
          '0%, 100%': { transform: 'translateY(0px)' },
          '50%': { transform: 'translateY(-12px)' },
        },
      },
      backgroundImage: {
        'gradient-radial': 'radial-gradient(var(--tw-gradient-stops))',
      },
    },
  },
  plugins: [],
}
