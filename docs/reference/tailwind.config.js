/** @type {import('tailwindcss').Config} */
module.exports = {
    content: [
        "./src/**/*.{js,jsx,ts,tsx}",
        "./docs/**/*.{md,mdx}",
    ],
    theme: {
        extend: {
            colors: {
                primary: "#FF9935",
            },
        },
    },
    plugins: [],
    corePlugins: {
        preflight: false,
    },
};
