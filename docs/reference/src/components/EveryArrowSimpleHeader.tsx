import React, { useState, useEffect } from "react";
import Link from "@docusaurus/Link";
import useBaseUrl from "@docusaurus/useBaseUrl";
import { HiMenu, HiX } from "react-icons/hi";

const MAIN_SITE_URL = "https://everyarrow.io";

const NAV_LINKS = [
    { name: "Solutions", href: `${MAIN_SITE_URL}/solutions/overview` },
    { name: "Capabilities", href: `${MAIN_SITE_URL}/capabilities/overview` },
    { name: "Company", href: `${MAIN_SITE_URL}/company/about` },
    { name: "Resources", href: `${MAIN_SITE_URL}/blogs` },
];

export default function EveryArrowSimpleHeader() {
    const [isMobileMenuOpen, setIsMobileMenuOpen] = useState(false);
    const [scrolled, setScrolled] = useState(false);
    const logoUrl = useBaseUrl("/img/logo.svg");

    useEffect(() => {
        const handleScroll = () => setScrolled(window.scrollY > 20);
        window.addEventListener("scroll", handleScroll);
        return () => window.removeEventListener("scroll", handleScroll);
    }, []);

    return (
        <header
            className={`sticky top-4 z-[500] mx-auto w-[98%] sm:w-[95%] max-w-7xl rounded-2xl border border-black/5 bg-white transition-all duration-300 ease-in-out ${scrolled ? "shadow-lg scale-[0.99]" : "shadow-[0_24px_60px_-30px_rgba(15,23,42,0.45)]"
                }`}
        >
            <nav className="flex items-center justify-between px-6 py-4">
                {/* Logo Section */}
                <div className="flex items-center gap-3">
                    <Link to="/" className="flex items-center gap-3 no-underline">
                        <div className="relative h-10 w-10 flex-shrink-0">
                            <img
                                src={logoUrl}
                                alt="EveryArrow Logo"
                                className="h-full w-full object-contain"
                            />
                        </div>
                        <div className="flex flex-col leading-tight">
                            <span className="text-xl font-bold tracking-tight text-[#0F172A]">
                                EveryArrow
                            </span>
                            <span className="text-[10px] font-medium text-[#64748B]">
                                Making Data Movement Predictable
                            </span>
                        </div>
                    </Link>
                </div>

                {/* Desktop Navigation */}
                <div className="hidden lg:flex items-center gap-8">
                    {NAV_LINKS.map((link) => (
                        <a
                            key={link.name}
                            href={link.href}
                            className="text-sm font-medium text-[#475569] transition-colors hover:text-[#FF9935] no-underline"
                        >
                            {link.name}
                        </a>
                    ))}
                    <a
                        href={`${MAIN_SITE_URL}/contact`}
                        className="rounded-xl bg-[#0F172A] px-5 py-2.5 text-sm font-semibold text-white transition-all hover:bg-[#1E293B] hover:shadow-md"
                    >
                        Talk to Us
                    </a>
                </div>

                {/* Mobile Menu Toggle */}
                <button
                    className="lg:hidden rounded-lg p-2 text-[#475569] hover:bg-black/5"
                    onClick={() => setIsMobileMenuOpen(!isMobileMenuOpen)}
                >
                    {isMobileMenuOpen ? <HiX size={24} /> : <HiMenu size={24} />}
                </button>
            </nav>

            {/* Mobile Navigation Menu */}
            {isMobileMenuOpen && (
                <div className="lg:hidden absolute top-full left-0 right-0 mt-2 rounded-2xl border border-black/5 bg-white p-4 shadow-xl animate-in fade-in slide-in-from-top-4 duration-200">
                    <div className="flex flex-col gap-4">
                        {NAV_LINKS.map((link) => (
                            <a
                                key={link.name}
                                href={link.href}
                                className="px-4 py-2 text-base font-medium text-[#475569] hover:bg-black/5 rounded-xl no-underline"
                                onClick={() => setIsMobileMenuOpen(false)}
                            >
                                {link.name}
                            </a>
                        ))}
                        <a
                            href={`${MAIN_SITE_URL}/contact`}
                            className="mx-4 mt-2 rounded-xl bg-[#FF9935] px-5 py-3 text-center text-sm font-semibold text-white shadow-sm"
                            onClick={() => setIsMobileMenuOpen(false)}
                        >
                            Talk to Us
                        </a>
                    </div>
                </div>
            )}
        </header>
    );
}
