package com.moneytracker.service;

import com.moneytracker.entity.Category;
import com.moneytracker.entity.CategoryKind;
import com.moneytracker.entity.Wallet;
import com.moneytracker.entity.WalletKind;
import com.moneytracker.repository.CategoryRepository;
import com.moneytracker.repository.WalletRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Every new user (member or guest) starts with a few wallets and a full category set. */
@Component
public class DefaultData {

    record DefaultWallet(String name, WalletKind kind, String color) {}

    record DefaultCategory(CategoryKind kind, String name, String icon, String color, List<String> keywords) {}

    static final List<DefaultWallet> WALLETS = List.of(
        new DefaultWallet("현금", WalletKind.CASH, "#16a34a"),
        new DefaultWallet("주거래 통장", WalletKind.BANK, "#2563eb"),
        new DefaultWallet("신용카드", WalletKind.CARD, "#e11d48"));

    static final List<DefaultCategory> CATEGORIES = List.of(
        // 지출
        new DefaultCategory(CategoryKind.EXPENSE, "식비", "🍚", "#f97316", List.of("밥", "점심", "저녁", "아침", "식사", "김밥", "라면", "국밥", "치킨", "피자", "햄버거", "버거", "고기", "회식", "분식", "떡볶이", "초밥", "식당")),
        new DefaultCategory(CategoryKind.EXPENSE, "카페·간식", "☕", "#a16207", List.of("커피", "카페", "스벅", "스타벅스", "메가커피", "빽다방", "컴포즈", "투썸", "이디야", "라떼", "아아", "디저트", "빵", "케이크", "간식", "아이스크림")),
        new DefaultCategory(CategoryKind.EXPENSE, "배달", "🛵", "#06b6d4", List.of("배달", "배민", "배달의민족", "쿠팡이츠", "요기요")),
        new DefaultCategory(CategoryKind.EXPENSE, "교통", "🚇", "#3b82f6", List.of("지하철", "버스", "택시", "카카오T", "교통", "기차", "KTX", "SRT", "주유", "기름", "주차", "톨비", "따릉이")),
        new DefaultCategory(CategoryKind.EXPENSE, "생활", "🧺", "#14b8a6", List.of("마트", "이마트", "홈플러스", "롯데마트", "코스트코", "편의점", "GS25", "CU", "세븐일레븐", "다이소", "생필품", "휴지", "세제")),
        new DefaultCategory(CategoryKind.EXPENSE, "쇼핑", "🛍️", "#ec4899", List.of("쇼핑", "쿠팡", "옷", "신발", "무신사", "올리브영", "화장품", "29CM", "지그재그")),
        new DefaultCategory(CategoryKind.EXPENSE, "주거·통신", "🏠", "#8b5cf6", List.of("월세", "관리비", "전기", "가스", "수도", "인터넷", "통신비", "휴대폰", "핸드폰")),
        new DefaultCategory(CategoryKind.EXPENSE, "구독", "🔁", "#6366f1", List.of("구독", "넷플릭스", "유튜브", "유튜브프리미엄", "스포티파이", "멜론", "디즈니", "티빙", "웨이브", "쿠팡와우", "왓챠", "ChatGPT", "Claude")),
        new DefaultCategory(CategoryKind.EXPENSE, "문화·여가", "🎬", "#eab308", List.of("영화", "CGV", "메가박스", "롯데시네마", "공연", "전시", "콘서트", "게임", "책", "노래방", "PC방", "여행", "숙소", "호텔")),
        new DefaultCategory(CategoryKind.EXPENSE, "건강", "💊", "#ef4444", List.of("병원", "약국", "약", "헬스", "PT", "필라테스", "요가", "치과", "안과", "피부과")),
        new DefaultCategory(CategoryKind.EXPENSE, "교육", "📚", "#0ea5e9", List.of("학원", "강의", "인강", "교재", "수강", "자격증", "시험")),
        new DefaultCategory(CategoryKind.EXPENSE, "경조사·선물", "🎁", "#d946ef", List.of("선물", "축의금", "조의금", "부조", "생일", "기념일")),
        new DefaultCategory(CategoryKind.EXPENSE, "기타 지출", "📦", "#94a3b8", List.of()),
        // 수입
        new DefaultCategory(CategoryKind.INCOME, "급여", "💼", "#2563eb", List.of("월급", "급여", "상여", "보너스", "성과급", "인센티브")),
        new DefaultCategory(CategoryKind.INCOME, "부수입", "💰", "#16a34a", List.of("알바", "부업", "외주", "프리랜서", "강연료")),
        new DefaultCategory(CategoryKind.INCOME, "용돈", "🧧", "#f59e0b", List.of("용돈")),
        new DefaultCategory(CategoryKind.INCOME, "금융수입", "📈", "#0d9488", List.of("이자", "배당", "배당금", "캐시백", "환급")),
        new DefaultCategory(CategoryKind.INCOME, "기타 수입", "📦", "#94a3b8", List.of("중고", "당근", "판매", "환불")));

    private final WalletRepository wallets;
    private final CategoryRepository categories;

    public DefaultData(WalletRepository wallets, CategoryRepository categories) {
        this.wallets = wallets;
        this.categories = categories;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void seedFor(String userId) {
        List<Wallet> newWallets = new ArrayList<>();
        for (int i = 0; i < WALLETS.size(); i++) {
            DefaultWallet w = WALLETS.get(i);
            newWallets.add(Wallet.create(userId, w.name(), w.kind(), 0, w.color(), i, false));
        }
        wallets.saveAll(newWallets);
        List<Category> newCategories = new ArrayList<>();
        for (int i = 0; i < CATEGORIES.size(); i++) {
            DefaultCategory c = CATEGORIES.get(i);
            newCategories.add(Category.create(userId, c.kind(), c.name(), c.icon(), c.color(), c.keywords(), i));
        }
        categories.saveAll(newCategories);
    }
}
