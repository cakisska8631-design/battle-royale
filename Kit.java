package kr.br;

public enum Kit {
    REAPER("리퍼", null, 0, "처치마다 최대 체력 +1칸, 피해 +1 (한도 없음)"),
    BOUNTY("현상금 사냥꾼", "bounty_crossbow", 0, "빛나는 표적을 잡으면 피해 +2"),
    GAMBLER("도박사", null, 20, "R: 랜덤 강화 또는 약화"),
    ASSASSIN("암살자", "dagger", 15, "뒤에서 피해 +50% / R: 적 뒤로 순간이동"),
    GUARD("파수꾼", "great_shield", 0, "받는 피해 -15%"),
    PLUNDER("약탈자", null, 0, "처치하면 체력 전부 회복"),
    GRAPPLE("갈고리꾼", "grapple_hook", 8, "R: 바라보는 곳으로 날아감"),
    TRAPPER("덫사냥꾼", null, 12, "R: 보이지 않는 속박 덫 설치"),
    GLADIATOR("검투사", "arena_sword", 30, "1:1이면 피해 +2 / R: 결투장 생성"),
    MEDIC("의무병", null, 25, "붕대 효과 2배 / R: 치료 구역"),
    BOMBER("폭파병", null, 10, "폭발 면역 / R: 폭탄 던지기"),
    TRACKER("추적자", null, 0, "다친 적의 흔적이 보임"),
    BREAKER("파쇄자", "war_hammer", 14, "갑옷 추가 파손 / R: 땅 내려치기"),
    LANCER("창기병", "long_spear", 9, "공격 거리 +1 / R: 돌진"),
    PUPPET("인형술사", null, 20, "R: 적을 속이는 분신"),
    ARCHER("궁수", "long_bow", 12, "화살 무한 / R: 5발 동시 발사"),
    IMMORTAL("불사신", null, 0, "죽을 피해를 1번 버팀"),
    COLLECTOR("수집가", null, 30, "상자 아이템 +1 / R: 가까운 상자 표시"),
    AVENGER("복수자", "great_sword", 20, "맞을수록 다음 공격 강화 / R: 피해 반사"),
    GHOST("유령", null, 18, "웅크리면 투명 / R: 벽 통과");

    public final String title, weapon, desc;
    public final int cooldown;
    Kit(String title, String weapon, int cooldown, String desc) {
        this.title = title; this.weapon = weapon; this.cooldown = cooldown; this.desc = desc;
    }
}
